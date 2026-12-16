package dev.continoid.android

import dev.continoid.android.sms.smsRequestId
import org.json.JSONArray
import org.json.JSONObject

/*
 * Call controls (draft call_controls_draft1, docs/protocol.md "Draft: Call controls"): authoritative
 * active-call controls (mute, speaker, hold, answer, decline, hang up) and control invocation/result
 * frames. Pure Kotlin and org.json so all shared vectors in protocol/test-vectors/call-controls-v1.json
 * and control-building logic run in plain JUnit.
 */

const val CALL_CONTROLS_FEATURE_KEY = "call_controls_draft1"

/** The calls.* kinds belonging to call_controls_draft1 (read by contract checks). */
object CallControlsKinds {
    const val CONTROLS = "calls.controls"
    const val CONTROL = "calls.control"
    const val CONTROL_RESULT = "calls.control_result"

    /** What a Mac may send to the phone. */
    val fromMac = setOf(CONTROL)
}

object CallControlsLimits {
    const val CONTROLS_MAX_BYTES = 2_048
    const val CONTROL_MAX_BYTES = 512
    const val CONTROL_RESULT_MAX_BYTES = 512
    const val NOTIFICATION_ID_MAX = 512
    const val CONTROL_ID_MAX = 64
    const val TITLE_MAX = 64
    const val CONTROLS_MAX = 6
    const val ACTION_TOKEN_ID_PREFIX_LEN = 16
}

enum class CallControlCallType(val wire: String) {
    INCOMING("incoming"),
    ONGOING("ongoing"),
    SCREENING("screening"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun fromWire(value: String): CallControlCallType? = entries.firstOrNull { it.wire == value }
    }
}

enum class CallControlRole(val wire: String) {
    ANSWER("answer"),
    DECLINE("decline"),
    HANG_UP("hang_up"),
    MUTE("mute"),
    SPEAKER("speaker"),
    HOLD("hold"),
    OTHER("other"),
    ;

    companion object {
        fun fromWireOrOther(value: String): CallControlRole = entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

enum class CallControlStatus(val wire: String) {
    DONE("done"),
    REFUSED("refused"),
    ;

    companion object {
        fun fromWire(value: String): CallControlStatus? = entries.firstOrNull { it.wire == value }
    }
}

enum class CallControlRefusal(val wire: String) {
    DISABLED("disabled"),
    NOT_FOUND("not_found"),
    UNAVAILABLE("unavailable"),
    PERMISSION_REQUIRED("permission_required"),
    FAILED("failed"),
    ;

    companion object {
        fun fromWireOrFailed(value: Any?): CallControlRefusal =
            (value as? String)?.let { raw -> entries.firstOrNull { it.wire == raw } } ?: FAILED
    }
}

data class CallControlItem(
    val id: String,
    val role: CallControlRole,
    val title: String,
    val active: Boolean? = null,
    val enabled: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("role", role.wire)
        .put("title", title)
        .put("enabled", enabled)
        .apply { if (active != null) put("active", active) }
}

data class CallControlsSnapshot(
    val notificationId: String,
    val callType: CallControlCallType,
    val controls: List<CallControlItem>,
    val dialerControls: List<CallControlItem> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("notificationId", notificationId)
        .put("callType", callType.wire)
        .put("controls", JSONArray(controls.take(CallControlsLimits.CONTROLS_MAX).map { it.toJson() }))
        .apply {
            if (dialerControls.isEmpty()) return@apply
            val extras = JSONArray()
            put("dialerControls", extras)
            for (control in dialerControls.take(12)) {
                extras.put(control.toJson())
                if (toString().toByteArray(Charsets.UTF_8).size > CallControlsLimits.CONTROLS_MAX_BYTES) {
                    extras.remove(extras.length() - 1)
                    break
                }
            }
            if (extras.length() == 0) remove("dialerControls")
        }
}

data class CallControlRequest(
    val requestId: String,
    val notificationId: String,
    val controlId: String,
    val desiredActive: Boolean? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("requestId", requestId.lowercase())
        .put("notificationId", notificationId)
        .put("controlId", controlId)
        .apply { if (desiredActive != null) put("desiredActive", desiredActive) }
}

data class CallControlResult(
    val requestId: String,
    val notificationId: String,
    val controlId: String,
    val status: CallControlStatus,
    val reason: CallControlRefusal? = null,
    val active: Boolean? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("requestId", requestId.lowercase())
        .put("notificationId", notificationId)
        .put("controlId", controlId)
        .put("status", status.wire)
        .apply {
            if (status == CallControlStatus.REFUSED) {
                put("reason", (reason ?: CallControlRefusal.FAILED).wire)
            }
            if (active != null) put("active", active)
        }
}

private fun cleanControlToken(value: Any?, maxLen: Int): String? {
    val text = value as? String ?: return null
    if (text.isBlank() || text.length > maxLen) return null
    if (text.any { it.isISOControl() }) return null
    return text
}

private fun notificationIdField(value: Any?): String? {
    val text = value as? String ?: return null
    if (text.isBlank() || text.length > CallControlsLimits.NOTIFICATION_ID_MAX) return null
    return text
}

private fun decodeCallControlItem(value: Any?): CallControlItem? {
    val obj = value as? JSONObject ?: return null
    val id = cleanControlToken(obj.opt("id"), CallControlsLimits.CONTROL_ID_MAX) ?: return null
    val roleRaw = obj.opt("role") as? String ?: return null
    val role = CallControlRole.fromWireOrOther(roleRaw)
    val title = cleanControlToken(obj.opt("title"), CallControlsLimits.TITLE_MAX) ?: return null
    val active = if (!obj.has("active") || obj.isNull("active")) {
        null
    } else {
        obj.opt("active") as? Boolean ?: return null
    }
    val enabled = if (!obj.has("enabled") || obj.isNull("enabled")) {
        true
    } else {
        obj.opt("enabled") as? Boolean ?: return null
    }
    return CallControlItem(id = id, role = role, title = title, active = active, enabled = enabled)
}

fun decodeCallControlsSnapshot(plaintext: ByteArray): CallControlsSnapshot? {
    if (plaintext.size > CallControlsLimits.CONTROLS_MAX_BYTES) return null
    val payload = strictJsonObjectNoDuplicates(plaintext) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L) return null
    val notificationId = notificationIdField(payload.opt("notificationId")) ?: return null
    val callType = (payload.opt("callType") as? String)?.let(CallControlCallType::fromWire) ?: return null
    val array = payload.opt("controls") as? JSONArray ?: return null
    val items = ArrayList<CallControlItem>(array.length().coerceAtMost(CallControlsLimits.CONTROLS_MAX))
    val seenIds = HashSet<String>()
    for (i in 0 until array.length()) {
        val decoded = decodeCallControlItem(array.opt(i)) ?: continue
        if (!seenIds.add(decoded.id)) continue
        if (items.size >= CallControlsLimits.CONTROLS_MAX) return null
        items.add(decoded)
    }
    val extras = payload.opt("dialerControls") as? JSONArray
    val dialer = if (extras != null && callType == CallControlCallType.ONGOING) {
        (0 until extras.length().coerceAtMost(12)).mapNotNull { index ->
            decodeCallControlItem(extras.opt(index))?.takeIf { it.id.startsWith("dialer:") && seenIds.add(it.id) }
        }
    } else emptyList()
    return CallControlsSnapshot(notificationId = notificationId, callType = callType, controls = items, dialerControls = dialer)
}

fun decodeCallControlRequest(plaintext: ByteArray): CallControlRequest? {
    if (plaintext.size > CallControlsLimits.CONTROL_MAX_BYTES) return null
    val payload = strictJsonObjectNoDuplicates(plaintext) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L) return null
    val requestId = smsRequestId(payload.opt("requestId")) ?: return null
    val notificationId = notificationIdField(payload.opt("notificationId")) ?: return null
    val controlId = cleanControlToken(payload.opt("controlId"), CallControlsLimits.CONTROL_ID_MAX) ?: return null
    val desiredActive = if (!payload.has("desiredActive") || payload.isNull("desiredActive")) {
        null
    } else {
        payload.opt("desiredActive") as? Boolean ?: return null
    }
    return CallControlRequest(
        requestId = requestId,
        notificationId = notificationId,
        controlId = controlId,
        desiredActive = desiredActive,
    )
}

fun decodeCallControlResult(plaintext: ByteArray): CallControlResult? {
    if (plaintext.size > CallControlsLimits.CONTROL_RESULT_MAX_BYTES) return null
    val payload = strictJsonObjectNoDuplicates(plaintext) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L) return null
    val requestId = smsRequestId(payload.opt("requestId")) ?: return null
    val notificationId = notificationIdField(payload.opt("notificationId")) ?: return null
    val controlId = cleanControlToken(payload.opt("controlId"), CallControlsLimits.CONTROL_ID_MAX) ?: return null
    val status = (payload.opt("status") as? String)?.let(CallControlStatus::fromWire) ?: return null
    val reason = if (status == CallControlStatus.REFUSED) {
        CallControlRefusal.fromWireOrFailed(payload.opt("reason"))
    } else {
        null
    }
    val active = if (!payload.has("active") || payload.isNull("active")) {
        null
    } else {
        payload.opt("active") as? Boolean ?: return null
    }
    return CallControlResult(
        requestId = requestId,
        notificationId = notificationId,
        controlId = controlId,
        status = status,
        reason = reason,
        active = active,
    )
}

// MARK: Control construction & notification action helpers

internal const val SYSTEM_ANSWER_CONTROL_ID = "sys:answer"
internal const val SYSTEM_DECLINE_CONTROL_ID = "sys:decline"
internal const val SYSTEM_HANG_UP_CONTROL_ID = "sys:hang_up"
internal const val AUDIO_MUTE_CONTROL_ID = "audio:mute"
internal const val AUDIO_SPEAKER_CONTROL_ID = "audio:speaker"
internal const val SYSTEM_KEYPAD_CONTROL_ID = "system:keypad"
private const val AUDIO_MUTE_CONTROL_TITLE = "Mute"
private const val AUDIO_SPEAKER_CONTROL_TITLE = "Speaker"

internal fun notificationControlId(actionToken: String): String =
    "notif:${actionToken.take(CallControlsLimits.ACTION_TOKEN_ID_PREFIX_LEN)}"

private fun normalizedControlWord(title: String): String =
    title.trim().lowercase().replace(Regex("\\s+"), " ")

internal val SYSTEM_CALL_ROLES = setOf(
    CallControlRole.ANSWER,
    CallControlRole.DECLINE,
    CallControlRole.HANG_UP,
)

internal fun isDuplicateSystemCallTitle(title: String): Boolean =
    classifyExtraCallControlRole(title).first in SYSTEM_CALL_ROLES

internal fun classifyExtraCallControlRole(title: String): Pair<CallControlRole, Boolean?> {
    val norm = normalizedControlWord(title)
    return when {
        norm in setOf("answer", "accept", "pick up") -> CallControlRole.ANSWER to null
        norm in setOf("decline", "reject", "dismiss", "ignore") -> CallControlRole.DECLINE to null
        norm in setOf("hang up", "hangup", "end", "end call", "disconnect") -> CallControlRole.HANG_UP to null
        norm in setOf("mute", "unmute", "mute mic", "unmute mic", "microphone") -> CallControlRole.MUTE to null
        norm in setOf("turn on speaker", "turn on speakerphone") -> CallControlRole.SPEAKER to false
        norm in setOf("turn off speaker", "turn off speakerphone") -> CallControlRole.SPEAKER to true
        norm in setOf("speaker", "speakerphone", "speaker off", "speaker on", "loudspeaker", "динамик", "громкая связь") -> CallControlRole.SPEAKER to null
        norm in setOf("unhold", "resume", "resume call", "off hold") -> CallControlRole.HOLD to true
        norm in setOf("hold", "pause", "put on hold") -> CallControlRole.HOLD to false
        norm.contains("hold") -> CallControlRole.HOLD to null
        else -> CallControlRole.OTHER to null
    }
}

internal fun sanitizeControlTitle(rawTitle: String): String? {
    val cleaned = rawTitle
        .replace(Regex("[\\p{Cntrl}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")
    if (cleaned.isEmpty()) return null
    return cleaned.take(CallControlsLimits.TITLE_MAX).trim().ifEmpty { null }
}

internal data class StoredCallControlRef(
    val controlId: String,
    val role: CallControlRole,
    val title: String,
    val active: Boolean? = null,
    val enabled: Boolean = true,
    val systemCallAction: String? = null,
    val actionToken: String? = null,
)

/**
 * Pure control builder for one active call: combines system call actions, authoritative Mute/Speaker
 * toggles for ongoing calls, and any non-duplicate notification actions up to [CallControlsLimits.CONTROLS_MAX].
 */
internal fun buildCallControlEntries(
    callType: CallControlCallType,
    systemActions: List<Pair<String, String>>,
    extraNotificationActions: List<Pair<String, String>>,
    audioMuted: Boolean?,
    speakerOn: Boolean?,
    systemKeypadTitle: String? = null,
): List<StoredCallControlRef> {
    val notificationControls = extraNotificationActions.mapNotNull { (token, rawTitle) ->
        val title = sanitizeControlTitle(rawTitle) ?: return@mapNotNull null
        val (role, active) = classifyExtraCallControlRole(title)
        StoredCallControlRef(notificationControlId(token), role, title, active, actionToken = token)
    }
    val result = ArrayList<StoredCallControlRef>(CallControlsLimits.CONTROLS_MAX)
    val seenIds = HashSet<String>()
    fun addUnique(item: StoredCallControlRef): Boolean {
        if (result.size >= CallControlsLimits.CONTROLS_MAX) return false
        if (!seenIds.add(item.controlId)) return false
        result.add(item)
        return true
    }

    val nonOngoingSystem = ArrayList<StoredCallControlRef>(systemActions.size)
    val coveredSystemRoles = HashSet<CallControlRole>()
    var hangUpControl: StoredCallControlRef? = null
    for ((actionKey, rawTitle) in systemActions) {
        val title = sanitizeControlTitle(rawTitle) ?: continue
        val ref = when (actionKey) {
            "answer" -> StoredCallControlRef(
                controlId = SYSTEM_ANSWER_CONTROL_ID,
                role = CallControlRole.ANSWER,
                title = title,
                systemCallAction = actionKey,
            )
            "decline" -> StoredCallControlRef(
                controlId = SYSTEM_DECLINE_CONTROL_ID,
                role = CallControlRole.DECLINE,
                title = title,
                systemCallAction = actionKey,
            )
            "hang_up" -> StoredCallControlRef(
                controlId = SYSTEM_HANG_UP_CONTROL_ID,
                role = CallControlRole.HANG_UP,
                title = title,
                systemCallAction = actionKey,
            )
            else -> null
        } ?: continue
        coveredSystemRoles.add(ref.role)
        if (actionKey == "hang_up") hangUpControl = ref
        nonOngoingSystem.add(ref)
    }

    if (callType == CallControlCallType.ONGOING && hangUpControl == null) {
        hangUpControl = notificationControls.firstOrNull { it.role == CallControlRole.HANG_UP }
        if (hangUpControl != null) coveredSystemRoles.add(CallControlRole.HANG_UP)
    }

    val reserveHangUp = if (callType == CallControlCallType.ONGOING && hangUpControl != null) 1 else 0

    if (callType == CallControlCallType.ONGOING) {
        if (audioMuted != null) {
            addUnique(
                StoredCallControlRef(
                    controlId = AUDIO_MUTE_CONTROL_ID,
                    role = CallControlRole.MUTE,
                    title = AUDIO_MUTE_CONTROL_TITLE,
                    active = audioMuted,
                )
            )
        }
        val dialerSpeaker = notificationControls.firstOrNull { it.role == CallControlRole.SPEAKER }
        if (dialerSpeaker != null) {
            addUnique(dialerSpeaker)
        } else if (speakerOn != null) {
            addUnique(
                StoredCallControlRef(
                    controlId = AUDIO_SPEAKER_CONTROL_ID,
                    role = CallControlRole.SPEAKER,
                    title = AUDIO_SPEAKER_CONTROL_TITLE,
                    active = speakerOn,
                )
            )
        }
    } else {
        for (item in nonOngoingSystem) {
            addUnique(item)
        }
    }

    for (control in notificationControls) {
        if (result.size >= CallControlsLimits.CONTROLS_MAX - reserveHangUp) break
        val role = control.role
        if (callType == CallControlCallType.ONGOING && audioMuted != null && role == CallControlRole.MUTE) continue
        if (role in SYSTEM_CALL_ROLES && !coveredSystemRoles.add(role)) continue
        addUnique(control)
    }

    if (callType == CallControlCallType.ONGOING && systemKeypadTitle != null &&
        result.size < CallControlsLimits.CONTROLS_MAX - reserveHangUp &&
        result.none { normalizedControlWord(it.title) in setOf("keypad", "dialpad", "dial pad", "клавиатура") }
    ) {
        addUnique(StoredCallControlRef(SYSTEM_KEYPAD_CONTROL_ID, CallControlRole.OTHER, systemKeypadTitle))
    }

    if (reserveHangUp == 1 && hangUpControl != null) {
        addUnique(hangUpControl)
    }

    return result
}

internal fun shouldRetainActionTokenAfterPerform(isCall: Boolean, systemCallAction: String?): Boolean =
    isCall && systemCallAction == null
