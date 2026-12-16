package dev.continoid.android

import org.json.JSONArray
import org.json.JSONObject

/**
 * Two small on-demand requests from the Mac, `notifications_snapshot_draft1` and `diagnostics_draft1`
 * (docs/protocol.md). Both are protocol 2, never agents, and both never store anything on the phone.
 */
const val NOTIFICATIONS_SNAPSHOT_FEATURE_KEY = "notifications_snapshot_draft1"
const val DIAGNOSTICS_FEATURE_KEY = "diagnostics_draft1"

object PhoneSnapshotKinds {
    const val REQUEST = "notifications.snapshot_request"
    const val SNAPSHOT = "notifications.snapshot"
}

object DiagnosticsKinds {
    const val REQUEST = "diagnostics.request"
    const val REPORT = "diagnostics.report"
}

internal data class PhoneReportRequest(val id: String?) {
    companion object {
        private val requestIdPattern = Regex("[a-f0-9-]{36}")

        fun decode(data: ByteArray): PhoneReportRequest? {
            if (data.size > 256) return null
            val json = runCatching { JSONObject(data.toString(Charsets.UTF_8)) }.getOrNull() ?: return null
            if (json.opt("version") != 1) return null
            val id = if (json.has("requestId")) {
                (json.opt("requestId") as? String)?.takeIf(requestIdPattern::matches) ?: return null
            } else null
            return PhoneReportRequest(id)
        }
    }
}

private const val SNAPSHOT_MAX_ITEMS = 20
private const val SNAPSHOT_MAX_BYTES = 16_384
private const val DIAGNOSTICS_MAX_REPORT_CHARS = 30_000

/** One item of what is on the phone now, only the fields the Mac shows. */
data class MacNotificationItem(val app: String, val title: String, val text: String, val postedAt: Long, val packageName: String)

/** `notifications.snapshot`: newest first, at most 20, within the 16 KiB payload bound. */
fun notificationsSnapshotPayload(
    items: List<MacNotificationItem>,
    truncated: Boolean,
    requestId: String? = null,
    available: Boolean = true,
): ByteArray {
    val array = JSONArray()
    val payload = JSONObject().put("version", 1).put("items", array).put("truncated", truncated)
    requestId?.let { payload.put("requestId", it).put("available", available) }
    var more = truncated || items.size > SNAPSHOT_MAX_ITEMS
    for (item in items.take(SNAPSHOT_MAX_ITEMS)) {
        val entry = JSONObject()
            .put("app", boundedPhoneText(item.app, 128))
            .put("title", boundedPhoneText(item.title, 128))
            .put("text", boundedPhoneText(item.text, 512))
            .put("postedAt", item.postedAt.coerceAtLeast(0))
        if (requestId != null) entry.put("packageName", boundedPhoneText(item.packageName, 256))
        array.put(entry)
        if (payload.toString().toByteArray(Charsets.UTF_8).size > SNAPSHOT_MAX_BYTES) {
            array.remove(array.length() - 1)
            more = true
            break
        }
    }
    payload.put("truncated", more)
    return payload.toString().toByteArray(Charsets.UTF_8)
}

/** Truncate at a Unicode code point boundary, using the same byte limit as the Mac. */
internal fun boundedPhoneText(text: String, maxBytes: Int): String {
    var end = 0
    var bytes = 0
    while (end < text.length) {
        val codePoint = text.codePointAt(end)
        bytes += when {
            codePoint <= 0x7f -> 1
            codePoint <= 0x7ff -> 2
            codePoint <= 0xffff -> 3
            else -> 4
        }
        if (bytes > maxBytes) break
        end += Character.charCount(codePoint)
    }
    return text.substring(0, end)
}

/** Keep the newest events and preserve valid JSON inside the encrypted message's byte limit. */
fun diagnosticsReportPayload(report: String, requestId: String? = null): ByteArray {
    val objectReport = JSONObject(report)
    val events = objectReport.optJSONArray("events") ?: JSONArray()
    val payload = JSONObject().put("version", 1)
    requestId?.let { payload.put("requestId", it) }
    var firstEvent = 0
    while (true) {
        objectReport.put("events", JSONArray().apply {
            for (index in firstEvent until events.length()) put(events.get(index))
        })
        if (firstEvent != 0) objectReport.put("truncatedEvents", firstEvent)
        val compact = objectReport.toString()
        val bytes = payload.put("report", compact).toString().toByteArray(Charsets.UTF_8)
        if (compact.toByteArray(Charsets.UTF_8).size <= DIAGNOSTICS_MAX_REPORT_CHARS && bytes.size <= 32_768) {
            return bytes
        }
        if (firstEvent == events.length()) {
            // Keep the core report if a very large device list alone filled the payload.
            objectReport.remove("devices") ?: error("Diagnostics metadata exceeds the response limit")
            objectReport.put("truncatedDevices", true)
        } else {
            firstEvent += minOf(16, events.length() - firstEvent)
        }
    }
}
