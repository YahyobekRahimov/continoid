package dev.continoid.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fresh installations advertise client capabilities for Mac-owned features and leave local
 * optional features off. The complete features.update remains valid for older peers.
 */
class OffByDefaultProtocolTest {
    @Test
    fun freshInstallCapabilitiesAreAValidFeatureState() {
        val values = JSONObject()
        ContinoidFeature.entries.forEach { values.put(it.key, dev.continoid.android.setup.DefaultsGeneration.featureDefault(it, dev.continoid.android.setup.DefaultsGeneration.OFF_UNTIL_CHOSEN)) }
        val payload = JSONObject().put("version", 1).put("features", values).toString().toByteArray()
        val decoded = decodeFeatureState(payload)
        assertTrue(decoded.toString(), decoded is FeatureStateDecoding.State)
        decoded as FeatureStateDecoding.State
        val capabilities = setOf(ContinoidFeature.REMOTE_INPUT, ContinoidFeature.MEDIA,
            ContinoidFeature.MAC_ACTIONS, ContinoidFeature.SCREEN_CONTROL)
        // Keys read outside this map (FLAG_FEATURE_KEYS, decodeFeatureFlag) are checked where they are read.
        assertEquals(ContinoidFeature.entries.filter { it.key !in FLAG_FEATURE_KEYS }.associateWith { it in capabilities }, decoded.features)
        FLAG_FEATURE_KEYS.forEach { key ->
            assertEquals(key == ContinoidFeature.SCREEN_CONTROL.key, decodeFeatureFlag(payload, key))
        }
    }
}
