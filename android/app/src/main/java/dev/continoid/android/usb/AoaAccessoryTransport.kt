package dev.continoid.android.usb

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import dev.continoid.android.ContinoidApplication
import java.io.Closeable
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

internal const val USB_HANDOFF_TIMEOUT_MILLIS = 15_000L

/** The USB record is one accessory bulk transfer, independent of the session's TCP read sizes. */
internal object AoaPacket {
    // A short final USB packet, within the Android accessory driver’s 16 KiB read limit.
    const val BYTES = 16_383
    const val MAX_PAYLOAD = BYTES - 2
    val HELLO = "continoid-aoa/1".toByteArray(Charsets.UTF_8)
    val READY = "ready".toByteArray(Charsets.UTF_8)

    fun encode(data: ByteArray, count: Int = data.size): ByteArray {
        require(count in 1..MAX_PAYLOAD && count <= data.size)
        return ByteArray(BYTES).also { packet ->
            packet[0] = (count shr 8).toByte()
            packet[1] = count.toByte()
            data.copyInto(packet, 2, 0, count)
        }
    }

    fun decode(packet: ByteArray): ByteArray? {
        if (packet.size != BYTES) return null
        val count = ((packet[0].toInt() and 255) shl 8) or (packet[1].toInt() and 255)
        if (count !in 1..MAX_PAYLOAD) return null
        return packet.copyOfRange(2, 2 + count)
    }

    /** Android can discard the unread part of a transfer if a smaller buffer is supplied. */
    fun read(input: InputStream): ByteArray? {
        val packet = ByteArray(BYTES)
        if (input.read(packet) != BYTES) return null
        return decode(packet)
    }
}

internal fun UsbAccessory.isContinoidAccessory(): Boolean =
    manufacturer == "Continoid" && model == "Continoid USB" && version == "1"

/** Android's USB chooser grants the accessory to this activity. Verify the actual attached accessory
 * and its permission again before handing it to the already-enabled connection service. */
class UsbAccessoryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
            (application as? ContinoidApplication)?.usbAccessoryAttached()
        }
        finish()
    }
}

/** One Android Open Accessory connection. Only a trusted Mac ID can cause an automatic pairing offer;
 * a new device waits for a user choice. The identity and all application messages are authenticated by PairingCoordinator. */
internal class AoaAccessoryTransport(
    private val context: Context,
    private val canReconnect: (macId: String) -> Boolean,
    private val connect: (macId: String, socket: Socket, manual: Boolean) -> Boolean,
) {
    private val manager = context.getSystemService(UsbManager::class.java)
    private val worker = Executors.newCachedThreadPool { runnable -> Thread(runnable, "continoid-aoa").apply { isDaemon = true } }
    private var enabled = false
    private var current: Bridge? = null
    private var approvedMac: String? = null
    private val mutablePeer = MutableStateFlow<String?>(null)
    val peer = mutablePeer.asStateFlow()
    private var registered = false
    private val main = Handler(Looper.getMainLooper())
    private val permissionAction = "${context.packageName}.USB_ACCESSORY_PERMISSION"
    private var askedPermission: UsbAccessory? = null
    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == permissionAction && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) attached()
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == UsbManager.ACTION_USB_ACCESSORY_DETACHED) {
                synchronized(this@AoaAccessoryTransport) {
                    val attached = manager?.accessoryList.orEmpty()
                    if (askedPermission !in attached) askedPermission = null
                    if (current?.accessory !in attached) {
                        current?.close()
                        current = null
                        approvedMac = null
                        mutablePeer.value = null
                    }
                }
            }
        }
    }

    @Synchronized fun start() {
        enabled = true
        if (!registered) {
            ContextCompat.registerReceiver(context, receiver, IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED), ContextCompat.RECEIVER_EXPORTED)
            ContextCompat.registerReceiver(context, permissionReceiver, IntentFilter(permissionAction), ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
        attached()
    }

    @Synchronized fun attached() {
        if (!enabled || current != null) return
        val usb = manager ?: return
        val accessory = usb.accessoryList.orEmpty().firstOrNull { it.isContinoidAccessory() } ?: return
        if (!usb.hasPermission(accessory)) {
            if (askedPermission != accessory) {
                askedPermission = accessory
                val permission = PendingIntent.getBroadcast(context, 0, Intent(permissionAction).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
                runCatching { usb.requestPermission(accessory, permission) }
            }
            return
        }
        val bridge = Bridge(accessory)
        current = bridge
        worker.execute { bridge.run(usb) }
    }

    /** The user selected the attached Mac in the ordinary pairing UI. The USB hello is still
     * only a device-ID hint: the six-digit comparison and identity proof happen in the session. */
    @Synchronized fun pair(macId: String): Boolean {
        if (!enabled || manager?.accessoryList.orEmpty().none { it.isContinoidAccessory() }) return false
        approvedMac = macId
        current?.wake()
        attached()
        return true
    }

    @Synchronized fun cancelPairing() { approvedMac = null }

    @Synchronized fun stop() {
        enabled = false
        if (registered) {
            context.unregisterReceiver(receiver)
            context.unregisterReceiver(permissionReceiver)
        }
        registered = false
        askedPermission = null
        approvedMac = null
        mutablePeer.value = null
        current?.close()
        current = null
    }

    private inner class Bridge(val accessory: UsbAccessory) : Closeable {
        private val closed = AtomicBoolean(false)
        private val choice = Semaphore(0)
        @Volatile private var descriptor: ParcelFileDescriptor? = null
        @Volatile private var wire: Socket? = null
        @Volatile private var session: Socket? = null

        fun run(usb: UsbManager) {
            try {
                val fd = usb.openAccessory(accessory) ?: return
                descriptor = fd
                if (closed.get()) { fd.close(); return }
                val incoming = FileInputStream(fd.fileDescriptor)
                val outgoing = FileOutputStream(fd.fileDescriptor)
                outgoing.write(AoaPacket.encode(AoaPacket.HELLO))
                val macId = AoaPacket.read(incoming)?.toString(Charsets.UTF_8) ?: return
                if (runCatching { UUID.fromString(macId).toString() }.getOrNull() != macId.lowercase()) return
                val id = macId.lowercase()
                synchronized(this@AoaAccessoryTransport) {
                    if (current !== this || closed.get()) return
                    mutablePeer.value = id
                }
                val manual = waitForChoice(id) ?: return
                if (closed.get()) return
                outgoing.write(AoaPacket.encode(AoaPacket.READY))

                // Both sockets are local and never exposed on Wi-Fi. The application keeps using
                // its normal session/reader and need not depend on a USB-specific encryption path.
                val loopback = InetAddress.getByName("127.0.0.1")
                val pair = ServerSocket(0, 1, loopback).use { listener ->
                    Socket(loopback, listener.localPort).apply { tcpNoDelay = true } to listener.accept().apply { tcpNoDelay = true }
                }
                session = pair.first
                wire = pair.second
                if (closed.get()) {
                    pair.first.close()
                    pair.second.close()
                    return
                }
                if (!connect(id, pair.first, manual)) {
                    outgoing.write(ByteArray(AoaPacket.BYTES))
                    return
                }
                worker.execute { sendUSB(pair.second.getInputStream(), outgoing) }
                val socketOut = pair.second.getOutputStream()
                while (!closed.get()) {
                    val data = AoaPacket.read(incoming) ?: break
                    socketOut.write(data)
                }
            } catch (_: Exception) {
                // Permission may be revoked or a cable can disappear during any I/O.
            } finally {
                close()
                synchronized(this@AoaAccessoryTransport) {
                    if (current === this) {
                        current = null
                        mutablePeer.value = null
                        if (enabled) main.postDelayed({ attached() }, 4_000)
                    }
                }
            }
        }

        private fun waitForChoice(id: String): Boolean? {
            while (!closed.get()) {
                val manual = synchronized(this@AoaAccessoryTransport) {
                    if (approvedMac == id) {
                        approvedMac = null
                        true
                    } else false
                }
                if (manual) return true
                if (canReconnect(id)) return false
                choice.tryAcquire(2, TimeUnit.SECONDS)
            }
            return null
        }

        fun wake() { choice.release() }

        private fun sendUSB(input: InputStream, output: OutputStream) {
            try {
                val bytes = ByteArray(AoaPacket.MAX_PAYLOAD)
                while (!closed.get()) {
                    val count = input.read(bytes)
                    if (count < 0) {
                        output.write(ByteArray(AoaPacket.BYTES))
                        break
                    }
                    if (count > 0) output.write(AoaPacket.encode(bytes, count))
                }
            } catch (_: Exception) {
                // A disconnected session is reflected at the other endpoint by closing USB.
            } finally {
                close()
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            wake()
            runCatching { wire?.close() }
            runCatching { session?.close() }
            runCatching { descriptor?.close() }
        }
    }
}
