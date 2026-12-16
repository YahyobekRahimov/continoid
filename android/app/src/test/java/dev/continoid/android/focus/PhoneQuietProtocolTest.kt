package dev.continoid.android.focus

import dev.continoid.android.ContinoidFeature
import dev.continoid.android.FLAG_FEATURE_KEYS
import dev.continoid.android.KNOWN_DRAFT_FEATURE_KEYS
import dev.continoid.android.featureEnabledByLegacyPeer
import dev.continoid.android.featureOnByDefault
import dev.continoid.android.needsDeviceGrant
import dev.continoid.android.setup.DefaultsGeneration
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneQuietProtocolTest {
    private val root = File(System.getProperty("continoid.repoRoot") ?: "../..")
    private val vectors = JSONObject(File(root, "protocol/test-vectors/phone-quiet-v1.json").readText())

    private fun vectorBytes(entry: JSONObject): ByteArray = when {
        entry.has("plaintextString") -> entry.getString("plaintextString").toByteArray(Charsets.UTF_8)
        else -> entry.getJSONObject("plaintext").toString().toByteArray(Charsets.UTF_8)
    }

    @Test fun statusVectorsMatchContract() {
        val list = vectors.getJSONArray("status")
        assertTrue(list.length() >= 20)
        for (i in 0 until list.length()) {
            val entry = list.getJSONObject(i)
            val name = entry.getString("name")
            val decoded = decodePhoneQuietStatus(vectorBytes(entry))
            val expect = entry.opt("expect")
            if (expect == "reject") {
                assertNull("status vector [$name] should reject", decoded)
            } else {
                val expected = expect as JSONObject
                assertNotNull("status vector [$name] should decode", decoded)
                decoded!!
                assertEquals(name, expected.getBoolean("dndAccess"), decoded.dndAccess)
                assertEquals(name, expected.getBoolean("dndActive"), decoded.dndActive)
                assertEquals(name, expected.getBoolean("dndOwned"), decoded.dndOwned)
                val expectedDndRem = if (expected.isNull("dndRemainingMs")) null else expected.getLong("dndRemainingMs")
                assertEquals(name, expectedDndRem, decoded.dndRemainingMs)
                assertEquals(name, expected.getString("ringerMode"), decoded.ringerMode.wire)
                assertEquals(name, expected.getBoolean("silenceOwned"), decoded.silenceOwned)
                val expectedSilRem = if (expected.isNull("silenceRemainingMs")) null else expected.getLong("silenceRemainingMs")
                assertEquals(name, expectedSilRem, decoded.silenceRemainingMs)
            }
        }
    }

    @Test fun setVectorsMatchContract() {
        val list = vectors.getJSONArray("set")
        assertTrue(list.length() >= 24)
        for (i in 0 until list.length()) {
            val entry = list.getJSONObject(i)
            val name = entry.getString("name")
            val decoded = decodePhoneQuietSetRequest(vectorBytes(entry))
            val expect = entry.opt("expect")
            if (expect == "reject") {
                assertNull("set vector [$name] should reject", decoded)
            } else {
                val expected = expect as JSONObject
                assertNotNull("set vector [$name] should decode", decoded)
                decoded!!
                assertEquals(name, expected.getString("requestId"), decoded.requestId)
                assertEquals(name, expected.getString("target"), decoded.target.wire)
                assertEquals(name, expected.getString("action"), decoded.action.wire)
                val expectedMode = if (expected.isNull("mode")) null else expected.getString("mode")
                assertEquals(name, expectedMode, decoded.mode?.wire)
                val expectedDuration = if (expected.isNull("durationSeconds")) null else expected.getInt("durationSeconds")
                assertEquals(name, expectedDuration, decoded.durationSeconds)
            }
        }
    }

    @Test fun resultVectorsMatchContract() {
        val list = vectors.getJSONArray("result")
        assertTrue(list.length() >= 18)
        for (i in 0 until list.length()) {
            val entry = list.getJSONObject(i)
            val name = entry.getString("name")
            val decoded = decodePhoneQuietResult(vectorBytes(entry))
            val expect = entry.opt("expect")
            if (expect == "reject") {
                assertNull("result vector [$name] should reject", decoded)
            } else {
                val expected = expect as JSONObject
                assertNotNull("result vector [$name] should decode", decoded)
                decoded!!
                assertEquals(name, expected.getString("requestId"), decoded.requestId)
                assertEquals(name, expected.getString("target"), decoded.target.wire)
                assertEquals(name, expected.getString("status"), decoded.status.wire)
                val expectedReason = if (expected.isNull("reason")) null else expected.getString("reason")
                assertEquals(name, expectedReason, decoded.reason?.wire)
            }
        }
    }

    @Test fun featureFlagDefaultsAndGoldenVectorExclusionMatchContract() {
        assertEquals(PHONE_QUIET_FEATURE_KEY, ContinoidFeature.PHONE_QUIET.key)
        assertTrue(PHONE_QUIET_FEATURE_KEY in FLAG_FEATURE_KEYS)
        assertFalse(PHONE_QUIET_FEATURE_KEY in KNOWN_DRAFT_FEATURE_KEYS)
        assertTrue(featureOnByDefault(ContinoidFeature.PHONE_QUIET))
        assertFalse(featureEnabledByLegacyPeer(ContinoidFeature.PHONE_QUIET))
        assertFalse(ContinoidFeature.PHONE_QUIET.needsDeviceGrant)
        assertTrue(DefaultsGeneration.featureDefault(ContinoidFeature.PHONE_QUIET, DefaultsGeneration.FEATURES_ON))
        assertFalse(DefaultsGeneration.featureDefault(ContinoidFeature.PHONE_QUIET, DefaultsGeneration.OFF_UNTIL_CHOSEN))
    }

    @Test fun roundTripEncodersProduceDecodableFrames() {
        val status = PhoneQuietStatus(
            dndAccess = true,
            dndActive = true,
            dndOwned = true,
            dndRemainingMs = 60_000L,
            ringerMode = RingerMode.VIBRATE,
            silenceOwned = true,
            silenceRemainingMs = 120_000L,
        )
        assertEquals(status, decodePhoneQuietStatus(status.toJson().toString().toByteArray()))

        val req = PhoneQuietSetRequest(
            requestId = "9C3D4E5F-1A2B-4C8D-9E0F-123456789ABC",
            target = QuietTarget.SILENCE,
            action = QuietAction.ON,
            mode = SilenceMode.VIBRATE,
            durationSeconds = 900,
        )
        assertEquals(req.copy(requestId = req.requestId.lowercase()), decodePhoneQuietSetRequest(req.toJson().toString().toByteArray()))

        val res = PhoneQuietResult(
            requestId = "9c3d4e5f-1a2b-4c8d-9e0f-123456789abc",
            target = QuietTarget.DND,
            status = QuietResultStatus.REFUSED,
            reason = QuietRefusalReason.PERMISSION_REQUIRED,
        )
        assertEquals(res, decodePhoneQuietResult(res.toJson().toString().toByteArray()))
    }
}
