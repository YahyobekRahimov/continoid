package dev.continoid.android.dialer

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import dev.continoid.android.CallControlRole
import dev.continoid.android.ContinoidNotificationListenerService
import dev.continoid.android.R
import dev.continoid.android.StoredCallControlRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class DialerCallScope(val id: String, val packages: Set<String>)

internal enum class DialerButton(val label: Int, val role: CallControlRole = CallControlRole.OTHER) {
    SPEAKER(R.string.dialer_control_speaker, CallControlRole.SPEAKER),
    AUDIO(R.string.dialer_control_audio), HANDSET(R.string.dialer_control_handset),
    BLUETOOTH(R.string.dialer_control_bluetooth), MUTE(R.string.dialer_control_mute, CallControlRole.MUTE),
    RECORD(R.string.dialer_control_record), STOP_RECORD(R.string.dialer_control_stop_record),
    KEYPAD(R.string.call_control_keypad_on_phone), ADD(R.string.dialer_control_add),
    HOLD(R.string.dialer_control_hold, CallControlRole.HOLD), RESUME(R.string.dialer_control_resume, CallControlRole.HOLD),
    MERGE(R.string.dialer_control_merge), SWAP(R.string.dialer_control_swap), VIDEO(R.string.dialer_control_video),
    MORE(R.string.dialer_control_more);

    val controlId: String get() = "dialer:${name.lowercase()}"
}

private val dialerLabels = mapOf(
    DialerButton.SPEAKER to setOf("speaker", "phone speaker", "speakerphone", "loudspeaker", "turn speaker on", "turn speaker off", "turn on speaker", "turn off speaker", "speaker on", "speaker off", "динамик", "громкая связь"),
    DialerButton.AUDIO to setOf("audio", "audio output", "audio route", "sound output", "вывод звука"),
    DialerButton.HANDSET to setOf("phone", "handset", "earpiece", "phone earpiece", "this phone", "телефон"),
    DialerButton.BLUETOOTH to setOf("bluetooth"),
    DialerButton.MUTE to setOf("mute", "unmute", "mute microphone", "unmute microphone", "микрофон"),
    DialerButton.RECORD to setOf("record", "record call", "call recording", "start recording", "start call recording", "запись", "записать звонок"),
    DialerButton.STOP_RECORD to setOf("stop recording", "stop call recording", "end recording", "остановить запись"),
    DialerButton.KEYPAD to setOf("keypad", "dialpad", "dial pad", "show keypad", "hide keypad", "клавиатура"),
    DialerButton.ADD to setOf("add call", "add a call", "добавить вызов"),
    DialerButton.HOLD to setOf("hold", "hold call", "put on hold", "удержание"),
    DialerButton.RESUME to setOf("unhold", "resume", "resume call", "возобновить"),
    DialerButton.MERGE to setOf("merge", "merge calls", "объединить вызовы"),
    DialerButton.SWAP to setOf("swap", "swap calls", "switch calls", "переключить вызовы"),
    DialerButton.VIDEO to setOf("video call", "switch to video", "видеовызов"),
    DialerButton.MORE to setOf("more", "more options", "more call options", "more call controls", "ещё"),
)

private val dialerIds = mapOf(
    "incall_audio_button" to DialerButton.AUDIO, "audio_button" to DialerButton.AUDIO, "audio_route_button" to DialerButton.AUDIO,
    "speaker_button" to DialerButton.SPEAKER, "speakerphone_button" to DialerButton.SPEAKER, "toggle_speaker" to DialerButton.SPEAKER,
    "dialpad_button" to DialerButton.KEYPAD, "keypad_button" to DialerButton.KEYPAD,
    "add_call_button" to DialerButton.ADD, "merge_call_button" to DialerButton.MERGE,
    "swap_call_button" to DialerButton.SWAP,
)

internal fun dialerButton(description: String?, text: String?, resource: String?): DialerButton? {
    for (label in listOfNotNull(description, text)) {
        val normalized = label.trim().lowercase().replace(",", "")
        if (normalized.startsWith("audio output ") || normalized.startsWith("audio route ")) return DialerButton.AUDIO
        dialerLabels.entries.firstOrNull { normalized in it.value }?.let { return it.key }
    }
    return dialerIds[resource?.substringAfterLast('/')]
}

/** Separate opt-in service. Only reads button metadata from the dialer during a tracked call. */
class DialerControlsService : AccessibilityService() {
    private data class Snapshot(val id: String, val controls: List<StoredCallControlRef>)

    private val handler = Handler(Looper.getMainLooper())
    private val speakerLane = Mutex()
    @Volatile private var snapshot: Snapshot? = null
    private var openMoreMenuUntil = 0L
    private var openMoreMenuFor: String? = null
    private val refreshTask = Runnable { refreshControls() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        current = this
        refreshControls()
        ContinoidNotificationListenerService.dialerControlsChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun disconnect() {
        handler.removeCallbacks(refreshTask)
        if (current === this) {
            current = null
            snapshot = null
            ContinoidNotificationListenerService.dialerControlsChanged()
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun refreshControls() {
        handler.removeCallbacks(refreshTask)
        val scope = ContinoidNotificationListenerService.dialerCallScope()
        val updated = scope?.let { Snapshot(it.id, controlsFor(buttons(it).keys)) }
        if (updated != snapshot) {
            snapshot = updated
            ContinoidNotificationListenerService.dialerControlsChanged()
        }
        if (scope != null) handler.postDelayed(refreshTask, 650)
    }

    private fun controlsFor(buttons: Set<DialerButton>): List<StoredCallControlRef> {
        val controls = DialerButton.entries.filter { it in buttons && it != DialerButton.HANDSET && it != DialerButton.MUTE }.toMutableList()
        if (DialerButton.AUDIO in controls && DialerButton.SPEAKER !in controls) controls.add(0, DialerButton.SPEAKER)
        return controls.map { StoredCallControlRef(it.controlId, it.role, getString(it.label)) }
    }

    private fun buttons(scope: DialerCallScope): Map<DialerButton, AccessibilityNodeInfo> {
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return emptyMap()
        val root = rootInActiveWindow ?: return emptyMap()
        if (root.packageName?.toString() !in scope.packages) return emptyMap()
        val matches = linkedMapOf<DialerButton, AccessibilityNodeInfo>()
        val ambiguous = hashSetOf<DialerButton>()
        var visited = 0
        var hasInCallResource = false
        fun visit(node: AccessibilityNodeInfo, parentButton: AccessibilityNodeInfo? = null, buttonDepth: Int = 0, depth: Int = 0) {
            if (++visited > 320 || depth > 24 || !node.isVisibleToUser || node.packageName?.toString() !in scope.packages) return
            val resource = node.viewIdResourceName
            val name = resource?.substringAfterLast('/').orEmpty()
            if (name.startsWith("incall_") || name.startsWith("in_call_")) hasInCallResource = true
            val clickable = node.isClickable && node.isEnabled
            val target = if (clickable) node else parentButton?.takeIf { depth - buttonDepth <= 2 }
            if (target != null && node.isEnabled) {
                val button = dialerButton(node.contentDescription?.toString(), node.text?.toString(), resource)
                if (button != null) {
                    val prior = matches.putIfAbsent(button, target)
                    if (prior != null && prior != target) ambiguous.add(button)
                }
            }
            for (i in 0 until node.childCount.coerceAtMost(48)) {
                node.getChild(i)?.let { visit(it, target, if (clickable) depth else buttonDepth, depth + 1) }
            }
        }
        visit(root)
        matches.keys.removeAll(ambiguous)
        val anchors = matches.keys.count { it in inCallAnchors }
        val audioPicker = DialerButton.HANDSET in matches && DialerButton.SPEAKER in matches
        val moreMenu = openMoreMenuFor == scope.id && SystemClock.elapsedRealtime() < openMoreMenuUntil &&
            (DialerButton.RECORD in matches || DialerButton.STOP_RECORD in matches)
        return if (anchors >= 2 || (anchors > 0 && hasInCallResource) || audioPicker || moreMenu) matches else emptyMap()
    }

    private suspend fun perform(id: String, control: String, desiredSpeaker: Boolean?, allowed: () -> Boolean, openCallScreen: () -> Boolean, readSpeaker: () -> Boolean): Boolean =
        withContext(Dispatchers.Main.immediate) {
            if (control == DialerButton.SPEAKER.controlId) {
                return@withContext speakerLane.withLock {
                    val scope = callScope(id, allowed) ?: return@withLock false
                    val desired = desiredSpeaker ?: !readSpeaker()
                    val available = buttons(scope)
                    val speakerControls = if (DialerButton.SPEAKER in available || DialerButton.AUDIO in available) {
                        available
                    } else if (readSpeaker() != desired && openCallScreen()) {
                        withTimeoutOrNull(2_000) {
                            var controls = buttons(scope)
                            while (callScope(id, allowed) == scope &&
                                DialerButton.SPEAKER !in controls && DialerButton.AUDIO !in controls) {
                                delay(100)
                                controls = buttons(scope)
                            }
                            controls
                        }.orEmpty()
                    } else emptyMap()
                    val applied = callScope(id, allowed) == scope &&
                        changeSpeaker(scope, speakerControls, desired, allowed, readSpeaker)
                    refreshControls()
                    applied
                }
            }
            val scope = callScope(id, allowed) ?: return@withContext false
            val available = buttons(scope)
            val button = DialerButton.entries.firstOrNull { it.controlId == control } ?: return@withContext false
            val applied = available[button]?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            if (applied && button == DialerButton.MORE) {
                openMoreMenuFor = scope.id
                openMoreMenuUntil = SystemClock.elapsedRealtime() + 20_000
            }
            refreshControls()
            applied
        }

    private fun callScope(id: String, allowed: () -> Boolean): DialerCallScope? {
        if (!allowed() || current !== this) return null
        return ContinoidNotificationListenerService.dialerCallScope()?.takeIf { it.id == id }
    }

    private suspend fun changeSpeaker(
        scope: DialerCallScope,
        available: Map<DialerButton, AccessibilityNodeInfo>,
        desired: Boolean,
        allowed: () -> Boolean,
        readSpeaker: () -> Boolean,
    ): Boolean {
        if (readSpeaker() == desired) return true
        if (!(DialerButton.HANDSET in available && DialerButton.SPEAKER in available)) {
            val button = available[DialerButton.SPEAKER] ?: available[DialerButton.AUDIO] ?: return false
            if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return false
        }
        var selectedRoute = false
        return withTimeoutOrNull(1_800) {
            while (allowed() && current === this@DialerControlsService && ContinoidNotificationListenerService.dialerCallScope() == scope) {
                if (readSpeaker() == desired) return@withTimeoutOrNull true
                val menu = buttons(scope)
                val handset = menu[DialerButton.HANDSET]
                val speaker = menu[DialerButton.SPEAKER]
                if (!selectedRoute && handset != null && speaker != null) {
                    selectedRoute = true
                    if (!(if (desired) speaker else handset).performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@withTimeoutOrNull false
                }
                delay(100)
            }
            false
        } ?: false
    }

    companion object {
        private val inCallAnchors = setOf(DialerButton.SPEAKER, DialerButton.AUDIO, DialerButton.MUTE, DialerButton.HOLD, DialerButton.RESUME)
        @Volatile private var current: DialerControlsService? = null

        internal fun enabled(): Boolean = current != null

        internal fun refresh() {
            current?.let { service ->
                service.handler.removeCallbacks(service.refreshTask)
                service.handler.post(service.refreshTask)
            }
        }

        internal fun controls(id: String): List<StoredCallControlRef> =
            current?.snapshot?.takeIf { it.id == id }?.controls.orEmpty()

        internal suspend fun invoke(
            id: String,
            control: String,
            speaker: Boolean?,
            allowed: () -> Boolean,
            openCallScreen: () -> Boolean = { false },
            readSpeaker: () -> Boolean,
        ): Boolean =
            current?.perform(id, control, speaker, allowed, openCallScreen, readSpeaker) == true
    }
}
