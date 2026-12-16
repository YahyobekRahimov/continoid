package dev.continoid.android.focus

import dev.continoid.android.jsonInteger
import dev.continoid.android.sms.smsRequestId
import dev.continoid.android.strictJsonObjectNoDuplicates
import org.json.JSONObject

/*
 * Phone quiet controls (draft phone_quiet_draft1, docs/protocol.md "Draft: Phone quiet controls"):
 * remote Do Not Disturb and ringer silence commands with optional duration timers, live remaining
 * countdowns, and explicit request results. Pure Kotlin and org.json so all vectors in
 * protocol/test-vectors/phone-quiet-v1.json run in plain JUnit.
 */

const val PHONE_QUIET_FEATURE_KEY = "phone_quiet_draft1"

/** The phone.* kinds belonging to phone_quiet_draft1 (read by contract checks). */
object PhoneQuietKinds {
    const val STATUS = "phone.quiet_status"
    const val SET = "phone.quiet_set"
    const val RESULT = "phone.quiet_result"

    /** What a Mac may send to the phone. */
    val fromMac = setOf(SET)
}

object PhoneQuietLimits {
    const val STATUS_MAX_BYTES = 1_024
    const val SET_MAX_BYTES = 512
    const val RESULT_MAX_BYTES = 512
    const val MAX_DURATION_SECONDS = 86_400
    const val MAX_REMAINING_MS = 86_400_000L
    const val RATE_LIMIT_MAX_REQUESTS = 5
    const val RATE_LIMIT_WINDOW_MS = 10_000L
}

enum class RingerMode(val wire: String) {
    NORMAL("normal"),
    VIBRATE("vibrate"),
    SILENT("silent"),
    ;

    companion object {
        fun fromWire(value: String): RingerMode? = entries.firstOrNull { it.wire == value }
    }
}

enum class QuietTarget(val wire: String) {
    DND("dnd"),
    SILENCE("silence"),
    ;

    companion object {
        fun fromWire(value: String): QuietTarget? = entries.firstOrNull { it.wire == value }
    }
}

enum class QuietAction(val wire: String) {
    ON("on"),
    OFF("off"),
    ;

    companion object {
        fun fromWire(value: String): QuietAction? = entries.firstOrNull { it.wire == value }
    }
}

enum class SilenceMode(val wire: String) {
    SILENT("silent"),
    VIBRATE("vibrate"),
    ;

    companion object {
        fun fromWire(value: String): SilenceMode? = entries.firstOrNull { it.wire == value }
    }
}

enum class QuietResultStatus(val wire: String) {
    DONE("done"),
    REFUSED("refused"),
    ;

    companion object {
        fun fromWire(value: String): QuietResultStatus? = entries.firstOrNull { it.wire == value }
    }
}

enum class QuietRefusalReason(val wire: String) {
    DISABLED("disabled"),
    PERMISSION_REQUIRED("permission_required"),
    INVALID("invalid"),
    RATE_LIMITED("rate_limited"),
    UNAVAILABLE("unavailable"),
    FAILED("failed"),
    ;

    companion object {
        fun fromWireOrFailed(value: Any?): QuietRefusalReason =
            (value as? String)?.let { raw -> entries.firstOrNull { it.wire == raw } } ?: FAILED
    }
}

data class PhoneQuietStatus(
    val dndAccess: Boolean,
    val dndActive: Boolean,
    val dndOwned: Boolean,
    val dndRemainingMs: Long? = null,
    val ringerMode: RingerMode,
    val silenceOwned: Boolean,
    val silenceRemainingMs: Long? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("dndAccess", dndAccess)
        .put("dndActive", dndActive)
        .put("dndOwned", dndOwned)
        .apply {
            if (dndOwned && dndRemainingMs != null) {
                put("dndRemainingMs", dndRemainingMs.coerceIn(0L, PhoneQuietLimits.MAX_REMAINING_MS))
            }
        }
        .put("ringerMode", ringerMode.wire)
        .put("silenceOwned", silenceOwned)
        .apply {
            if (silenceOwned && silenceRemainingMs != null) {
                put("silenceRemainingMs", silenceRemainingMs.coerceIn(0L, PhoneQuietLimits.MAX_REMAINING_MS))
            }
        }
}

data class PhoneQuietSetRequest(
    val requestId: String,
    val target: QuietTarget,
    val action: QuietAction,
    val mode: SilenceMode? = null,
    val durationSeconds: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("requestId", requestId.lowercase())
        .put("target", target.wire)
        .put("action", action.wire)
        .apply {
            if (mode != null) put("mode", mode.wire)
            if (durationSeconds != null) put("durationSeconds", durationSeconds)
        }
}

data class PhoneQuietResult(
    val requestId: String,
    val target: QuietTarget,
    val status: QuietResultStatus,
    val reason: QuietRefusalReason? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("requestId", requestId.lowercase())
        .put("target", target.wire)
        .put("status", status.wire)
        .apply {
            if (status == QuietResultStatus.REFUSED) {
                put("reason", (reason ?: QuietRefusalReason.FAILED).wire)
            }
        }
}

private fun optionalRemainingMs(payload: JSONObject, key: String): Pair<Boolean, Long?> {
    if (!payload.has(key) || payload.isNull(key)) return true to null
    val parsed = jsonInteger(payload.opt(key))?.takeIf { it in 0L..PhoneQuietLimits.MAX_REMAINING_MS }
        ?: return false to null
    return true to parsed
}

fun decodePhoneQuietStatus(plaintext: ByteArray): PhoneQuietStatus? {
    if (plaintext.size > PhoneQuietLimits.STATUS_MAX_BYTES) return null
    val payload = strictJsonObjectNoDuplicates(plaintext) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L) return null
    val dndAccess = payload.opt("dndAccess") as? Boolean ?: return null
    val dndActive = payload.opt("dndActive") as? Boolean ?: return null
    val dndOwned = payload.opt("dndOwned") as? Boolean ?: return null
    val (dndRemValid, parsedDndRem) = optionalRemainingMs(payload, "dndRemainingMs")
    if (!dndRemValid) return null
    val ringerMode = (payload.opt("ringerMode") as? String)?.let(RingerMode::fromWire) ?: return null
    val silenceOwned = payload.opt("silenceOwned") as? Boolean ?: return null
    val (silRemValid, parsedSilRem) = optionalRemainingMs(payload, "silenceRemainingMs")
    if (!silRemValid) return null
    return PhoneQuietStatus(
        dndAccess = dndAccess,
        dndActive = dndActive,
        dndOwned = dndOwned,
        dndRemainingMs = if (dndOwned) parsedDndRem else null,
        ringerMode = ringerMode,
        silenceOwned = silenceOwned,
        silenceRemainingMs = if (silenceOwned) parsedSilRem else null,
    )
}

fun decodePhoneQuietSetRequest(plaintext: ByteArray): PhoneQuietSetRequest? {
    if (plaintext.size > PhoneQuietLimits.SET_MAX_BYTES) return null
    val payload = strictJsonObjectNoDuplicates(plaintext) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L) return null
    val requestId = smsRequestId(payload.opt("requestId")) ?: return null
    val target = (payload.opt("target") as? String)?.let(QuietTarget::fromWire) ?: return null
    val action = (payload.opt("action") as? String)?.let(QuietAction::fromWire) ?: return null

    val mode: SilenceMode? = if (!payload.has("mode") || payload.isNull("mode")) {
        if (target == QuietTarget.SILENCE && action == QuietAction.ON) SilenceMode.SILENT else null
    } else {
        if (target != QuietTarget.SILENCE || action != QuietAction.ON) return null
        (payload.opt("mode") as? String)?.let(SilenceMode::fromWire) ?: return null
    }

    val durationSeconds: Int? = if (!payload.has("durationSeconds") || payload.isNull("durationSeconds")) {
        null
    } else {
        if (action != QuietAction.ON) return null
        jsonInteger(payload.opt("durationSeconds"))
            ?.takeIf { it in 1L..PhoneQuietLimits.MAX_DURATION_SECONDS.toLong() }
            ?.toInt()
            ?: return null
    }

    return PhoneQuietSetRequest(
        requestId = requestId,
        target = target,
        action = action,
        mode = mode,
        durationSeconds = durationSeconds,
    )
}

fun decodePhoneQuietResult(plaintext: ByteArray): PhoneQuietResult? {
    if (plaintext.size > PhoneQuietLimits.RESULT_MAX_BYTES) return null
    val payload = strictJsonObjectNoDuplicates(plaintext) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L) return null
    val requestId = smsRequestId(payload.opt("requestId")) ?: return null
    val target = (payload.opt("target") as? String)?.let(QuietTarget::fromWire) ?: return null
    val status = (payload.opt("status") as? String)?.let(QuietResultStatus::fromWire) ?: return null
    val reason = if (status == QuietResultStatus.REFUSED) {
        QuietRefusalReason.fromWireOrFailed(payload.opt("reason"))
    } else {
        null
    }
    return PhoneQuietResult(
        requestId = requestId,
        target = target,
        status = status,
        reason = reason,
    )
}
