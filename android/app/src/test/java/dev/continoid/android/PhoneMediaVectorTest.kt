package dev.continoid.android

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * protocol/test-vectors/phone-media-v1.json (generator protocol/tools/phone_media_vectors.py): what plays on the
 * phone, decoded here and on the Mac from the same vectors.
 */
class PhoneMediaVectorTest {
    private val vectors = JSONObject(
        File(File(System.getProperty("continoid.repoRoot") ?: "../.."), "protocol/test-vectors/phone-media-v1.json").readText(),
    )

    @Test fun state() {
        val cases = vectors.getJSONArray("state")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val data = if (case.has("plaintextString")) {
                case.getString("plaintextString").toByteArray(Charsets.UTF_8)
            } else {
                case.getJSONObject("plaintext").toString().toByteArray(Charsets.UTF_8)
            }
            val decoded = PhoneMediaState.decode(data)
            val result: Any = if (decoded == null) {
                "reject"
            } else if (!decoded.active) {
                JSONObject().put("active", false)
            } else {
                JSONObject()
                    .put("active", true)
                    .put("player", decoded.player)
                    .put("title", decoded.title)
                    .put("artist", decoded.artist)
                    .put("album", decoded.album)
                    .put("playing", decoded.playing)
                    .put("position", decoded.positionMs)
                    .put("duration", decoded.durationMs)
                    .put("canPlay", decoded.canPlay)
                    .put("canPause", decoded.canPause)
                    .put("canNext", decoded.canNext)
                    .put("canPrevious", decoded.canPrevious)
            }
            assertEquals(case.getString("name"), canonical(case.get("expect")), canonical(result))
        }
    }

    @Test fun command() {
        val cases = vectors.getJSONArray("command")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val data = case.getJSONObject("plaintext").toString().toByteArray(Charsets.UTF_8)
            val decoded = decodePhoneMediaCommand(data)
            val result: Any = decoded?.let { JSONObject().put("command", it) } ?: "reject"
            assertEquals(case.getString("name"), canonical(case.get("expect")), canonical(result))
        }
    }

    private fun canonical(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().sorted().associateWith { canonical(value.opt(it)) }
        is Number -> value.toLong()
        else -> value
    }
}
