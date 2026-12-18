package dev.continoid.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.continoid.android.ui.deviceRings
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * Instant device rename over an authenticated protocol 2 session (the real PairingCoordinator and a
 * fake Mac over loopback): advertising `device_name_draft1`, pushing `device.name` immediately on
 * rename, and updating connections, trustedDevices, and deviceRings when the peer sends `device.name`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class DeviceNameSyncTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val macId = UUID.randomUUID().toString()
    private val phoneId = UUID.randomUUID().toString()
    private val macIdentity = java.security.KeyPairGenerator.getInstance("EC")
        .apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val macIdentityKey = Crypto.encodePublicKey(macIdentity)

    @Before
    fun keystore() = FakeAndroidKeyStore.install()

    private class Peer(val socket: Socket) {
        val frames = ProtocolStreamReader(socket.getInputStream())
        val output = socket.getOutputStream()

        fun read(): JSONObject = JSONObject((frames.next() as? ProtocolFrame.Json ?: error("closed or binary")).text)

        fun write(frame: JSONObject) {
            output.write((frame.toString() + "\n").toByteArray())
            output.flush()
        }
    }

    private fun Peer.sendTagged(key: ByteArray, message: Message) {
        val tagged = message.copy(tag = SessionSecurity.tag(SessionSecurity.envelopeKey(key), macId, message))
        write(JSONObject(tagged.encode()))
    }

    private fun waitFor(timeoutMillis: Long, condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < end) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    private fun pair(pairing: PairingCoordinator, server: ServerSocket, initialMacName: String): Triple<Peer, ByteArray, String> {
        pairing.pair(loopback.hostAddress!!, server.localPort, initialMacName)
        server.soTimeout = 10_000
        var peer: Peer
        var offer: JSONObject
        while (true) {
            peer = Peer(server.accept())
            offer = runCatching { peer.read() }.getOrNull() ?: continue
            if (offer.optString("kind") == "pairing.offer") break
        }
        val sessionId = offer.getString("sessionId")
        val mine = Crypto.generateKeyPair()
        val minePublic = Crypto.encodePublicKey(mine)
        peer.write(
            JSONObject().put("kind", "pairing.answer").put("sessionId", sessionId).put("deviceId", macId)
                .put("deviceName", initialMacName).put("publicKey", minePublic).put("protocolVersion", 2),
        )
        val phonePublic = peer.read().getString("publicKey")
        val material = Crypto.pairingMaterial(mine, phonePublic, sessionId, sasKeys = phonePublic to minePublic)
        assertTrue(waitFor(5_000) { pairing.pairingFlow.value is PairingState.Verification })
        pairing.confirm((pairing.pairingFlow.value as PairingState.Verification).token)
        assertEquals("pairing.confirm", peer.read().getString("kind"))
        val transcript = listOf("continoid-auth-v1", sessionId, phoneId, macId, phonePublic, minePublic).joinToString("\u0000").toByteArray()
        val signature = java.security.Signature.getInstance("SHA256withECDSA").apply {
            initSign(macIdentity.private)
            update(transcript)
        }.sign()
        peer.write(
            JSONObject().put("kind", "pairing.confirm").put("sessionId", sessionId).put("deviceId", macId)
                .put("identityKey", macIdentityKey)
                .put("proof", Crypto.confirmationProof(material.key, sessionId, macId, macIdentityKey))
                .put("signature", java.util.Base64.getEncoder().encodeToString(signature)),
        )
        assertTrue("paired", waitFor(5_000) { pairing.connections.value.any { it.deviceId == macId } })
        return Triple(peer, material.key, sessionId)
    }

    @Test
    fun decodeDeviceNamePayloadValidatesAndSanitizes() {
        assertEquals("Work Mac", decodeDeviceNamePayload("""{"version":1,"deviceName":"  Work Mac\u202E  "}""".toByteArray()))
        assertEquals(64, decodeDeviceNamePayload("""{"version":1,"deviceName":"${"a".repeat(80)}"}""".toByteArray())?.length)
        assertNull(decodeDeviceNamePayload("""{"version":2,"deviceName":"Work Mac"}""".toByteArray()))
        assertNull(decodeDeviceNamePayload("""{"version":1,"deviceName":"   "}""".toByteArray()))
        assertNull(decodeDeviceNamePayload("""{"version":1,"deviceName":123}""".toByteArray()))
        assertNull(decodeDeviceNamePayload("not json".toByteArray()))
    }

    @Test
    fun deviceNameChangesSyncBothDirectionsImmediately() {
        ServerSocket(0, 8, loopback).use { server ->
            val context = ApplicationProvider.getApplicationContext<Application>()
            val freePort = ServerSocket(0, 1, loopback).use { it.localPort }
            val pairing = PairingCoordinator(context, phoneId, "Pixel 8", port = freePort, settings = ContinoidSettings(context, "Pixel 8"))
            val (peer, key, sessionId) = pair(pairing, server, "Old Mac")
            peer.socket.soTimeout = 10_000

            // Phone advertises device_name_draft1 in features.update.
            val phoneFeaturesMsg = generateSequence { peer.read() }.first { it.getString("kind") == "features.update" }
            val phoneFeaturesPlaintext = Crypto.decrypt(key, phoneFeaturesMsg.getString("nonce"), phoneFeaturesMsg.getString("ciphertext"))!!
            assertTrue(decodeFeatureFlag(phoneFeaturesPlaintext, DEVICE_NAME_FEATURE_KEY))

            // Mac advertises device_name_draft1 in features.update -> phone immediately sends its current device.name.
            val features = JSONObject().apply {
                ContinoidFeature.entries.forEach { put(it.key, true) }
                put(DEVICE_NAME_FEATURE_KEY, true)
            }
            val sealedFeatures = Crypto.encrypt(key, JSONObject().put("version", 1).put("features", features).toString().toByteArray())
            peer.sendTagged(
                key,
                Message(
                    kind = "features.update",
                    sessionId = sessionId,
                    messageId = UUID.randomUUID().toString(),
                    nonce = sealedFeatures.nonce,
                    ciphertext = sealedFeatures.ciphertext,
                ),
            )
            val initialNameMsg = generateSequence { peer.read() }.first { it.getString("kind") == "device.name" }
            val initialNamePlaintext = Crypto.decrypt(key, initialNameMsg.getString("nonce"), initialNameMsg.getString("ciphertext"))!!
            assertEquals("Pixel 8", decodeDeviceNamePayload(initialNamePlaintext))

            // Renaming the phone immediately pushes device.name over the active session.
            pairing.updateDeviceName("Pixel 10 Pro")
            val renamedMsg = generateSequence { peer.read() }.first { it.getString("kind") == "device.name" }
            val renamedPlaintext = Crypto.decrypt(key, renamedMsg.getString("nonce"), renamedMsg.getString("ciphertext"))!!
            assertEquals("Pixel 10 Pro", decodeDeviceNamePayload(renamedPlaintext))

            // Renaming the Mac immediately updates connections, trustedDevices, state, and deviceRings.
            val sealedMacRename = Crypto.encrypt(
                key,
                JSONObject().put("version", 1).put("deviceName", "Studio Mac").toString().toByteArray(),
            )
            val renameMessageId = UUID.randomUUID().toString()
            peer.sendTagged(
                key,
                Message(
                    kind = "device.name",
                    sessionId = sessionId,
                    messageId = renameMessageId,
                    nonce = sealedMacRename.nonce,
                    ciphertext = sealedMacRename.ciphertext,
                ),
            )
            assertTrue(
                "connections updated",
                waitFor(5_000) { pairing.connections.value.firstOrNull { it.deviceId == macId }?.peerName == "Studio Mac" },
            )
            assertTrue(
                "trustedDevices updated",
                waitFor(5_000) { pairing.trustedDevices.value.firstOrNull { it.id == macId }?.name == "Studio Mac" },
            )
            val state = pairing.state.value as? PairingState.Connected
            assertEquals("Studio Mac", state?.peerName)
            val rings = deviceRings(pairing.trustedDevices.value, emptyList(), pairing.connections.value, pairing.pairingFlow.value)
            assertEquals("Studio Mac", rings.firstOrNull { it.deviceId == macId }?.name)

            // Malformed or replayed device.name payloads are ignored without closing the session.
            val sealedBad = Crypto.encrypt(key, JSONObject().put("version", 1).put("deviceName", "   ").toString().toByteArray())
            peer.sendTagged(
                key,
                Message(
                    kind = "device.name",
                    sessionId = sessionId,
                    messageId = UUID.randomUUID().toString(),
                    nonce = sealedBad.nonce,
                    ciphertext = sealedBad.ciphertext,
                ),
            )
            Thread.sleep(200)
            assertEquals("Studio Mac", pairing.connections.value.firstOrNull { it.deviceId == macId }?.peerName)

            peer.socket.close()
        }
    }
}
