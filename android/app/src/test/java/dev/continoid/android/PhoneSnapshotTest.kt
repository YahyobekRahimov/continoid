package dev.continoid.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSnapshotTest {
    private val id = "01234567-89ab-cdef-0123-456789abcdef"

    @Test fun snapshotUsesUtf8LimitsAndEchoesTheRequest() {
        val name = "📱".repeat(50)
        val text = "📱".repeat(200)
        val item = MacNotificationItem(name, name, text, 100, "app.example")
        val bytes = notificationsSnapshotPayload(List(20) { item }, false, requestId = id)
        val snapshot = JSONObject(bytes.toString(Charsets.UTF_8))
        val first = snapshot.getJSONArray("items").getJSONObject(0)

        assertTrue(bytes.size <= 16_384)
        assertEquals(id, snapshot.getString("requestId"))
        assertEquals("app.example", first.getString("packageName"))
        assertEquals("📱".repeat(32), first.getString("title"))
        assertEquals("📱".repeat(128), first.getString("text"))
        assertTrue(snapshot.getBoolean("truncated"))
    }

    @Test fun largeDiagnosticsStaysValidAndKeepsTheNewestEvents() {
        val events = JSONArray().apply {
            repeat(300) { put(JSONObject().put("event", "x".repeat(128)).put("sequence", it)) }
        }
        val report = JSONObject().put("platform", "android").put("events", events).toString()
        val bytes = diagnosticsReportPayload(report, id)
        val wrapper = JSONObject(bytes.toString(Charsets.UTF_8))
        val collected = JSONObject(wrapper.getString("report"))
        val retained = collected.getJSONArray("events")

        assertTrue(bytes.size <= 32_768)
        assertEquals(id, wrapper.getString("requestId"))
        assertTrue(collected.getInt("truncatedEvents") > 0)
        assertEquals(299, retained.getJSONObject(retained.length() - 1).getInt("sequence"))
    }

    @Test fun aRequestIdIsOptionalButMustBeValidWhenSupplied() {
        assertEquals(PhoneReportRequest(id), PhoneReportRequest.decode(
            """{"version":1,"requestId":"$id"}""".toByteArray(),
        ))
        assertEquals(PhoneReportRequest(null), PhoneReportRequest.decode("""{"version":1}""".toByteArray()))
        assertNull(PhoneReportRequest.decode("""{"version":1,"requestId":"bad"}""".toByteArray()))
    }
}
