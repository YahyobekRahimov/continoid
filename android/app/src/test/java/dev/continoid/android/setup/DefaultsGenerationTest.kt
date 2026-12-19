package dev.continoid.android.setup

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.continoid.android.ContinoidFeature
import dev.continoid.android.controlledByMac
import dev.continoid.android.ContinoidSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Off until chosen on fresh installs; existing installs keep exactly their settings. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class DefaultsGenerationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun clear() {
        listOf("continoid", "continoid.settings", DefaultsGeneration.PREFERENCES).forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    /** What ContinoidApplication does at launch. */
    private fun launch(): ContinoidSettings {
        val identity = context.getSharedPreferences("continoid", Context.MODE_PRIVATE)
        val generation = DefaultsGeneration.settle(context, priorInstall = identity.contains("device_id"))
        if (!identity.contains("device_id")) identity.edit().putString("device_id", "new-device").commit()
        return ContinoidSettings(context, "Phone", generation)
    }

    @Test
    fun resolve() {
        assertEquals(DefaultsGeneration.OFF_UNTIL_CHOSEN, DefaultsGeneration.resolve(stored = null, priorInstall = false))
        assertEquals(DefaultsGeneration.FEATURES_ON, DefaultsGeneration.resolve(stored = null, priorInstall = true))
        assertEquals(DefaultsGeneration.OFF_UNTIL_CHOSEN, DefaultsGeneration.resolve(stored = DefaultsGeneration.OFF_UNTIL_CHOSEN, priorInstall = true))
        assertEquals(DefaultsGeneration.FEATURES_ON, DefaultsGeneration.resolve(stored = DefaultsGeneration.FEATURES_ON, priorInstall = false))
    }

    @Test
    fun aFreshInstallStartsWithLocalFeaturesOff() {
        val settings = launch()
        assertTrue(ContinoidFeature.entries.all { settings.state.value.globalFeatures.getValue(it) == it.controlledByMac })
        // Choosing turns one on, and it stays on at the next launch.
        settings.setGlobal(ContinoidFeature.CLIPBOARD, true)
        val next = launch()
        assertTrue(next.state.value.globalFeatures.getValue(ContinoidFeature.CLIPBOARD))
        assertFalse(next.state.value.globalFeatures.getValue(ContinoidFeature.FILES))
    }

    @Test
    fun macOwnedFeaturesIgnoreObsoletePhoneSwitches() {
        val prefs = context.getSharedPreferences("continoid.settings", Context.MODE_PRIVATE)
        val features = ContinoidFeature.entries.filter { it.controlledByMac }
        prefs.edit().apply {
            for (feature in features) {
                putBoolean("global.${feature.key}", false)
                putBoolean("device.mac.${feature.key}", false)
            }
        }.commit()
        val settings = launch()
        for (feature in features) {
            assertTrue(settings.isEnabled(feature, "mac"))
            settings.setGlobal(feature, false)
            settings.setForDevice("mac", feature, false)
            settings.setGlobalFromSync(feature, false)
            assertTrue(settings.isEnabled(feature, "mac"))
        }
        assertTrue(features.all { launch().isEnabled(it, "mac") })
    }

    @Test
    fun anUpgradeFrom010Beta1KeepsExistingSettingsAndLeavesNewCallQuietingOff() {
        // 0.10 beta 1: a device ID, Files switched off by hand, everything else never touched (on by default).
        context.getSharedPreferences("continoid", Context.MODE_PRIVATE).edit().putString("device_id", "old-device").commit()
        context.getSharedPreferences("continoid.settings", Context.MODE_PRIVATE).edit().putBoolean("global.files", false).putBoolean("global.remote_input_draft1", true).commit()
        // New call-state sharing requires explicit consent; existing Screen/SMS defaults stay off.
        val before = ContinoidFeature.entries.associateWith {
            it != ContinoidFeature.FILES && it != ContinoidFeature.SCREEN && it != ContinoidFeature.SMS && it != ContinoidFeature.CALL_QUIET &&
                it != ContinoidFeature.DIALER
        }
        val settings = launch()
        assertEquals(before, settings.state.value.globalFeatures)
        assertEquals(DefaultsGeneration.FEATURES_ON, context.getSharedPreferences(DefaultsGeneration.PREFERENCES, Context.MODE_PRIVATE).getInt(DefaultsGeneration.KEY, 0))
        // Reset > Settings clears the switches, not the generation: back to this install's own defaults.
        context.getSharedPreferences("continoid.settings", Context.MODE_PRIVATE).edit().clear().commit()
        val reset = launch()
        assertTrue(ContinoidFeature.entries.filter {
            it != ContinoidFeature.SCREEN && it != ContinoidFeature.SMS && it != ContinoidFeature.CALL_QUIET &&
                it != ContinoidFeature.DIALER
        }.all { reset.state.value.globalFeatures.getValue(it) })
        assertTrue(reset.state.value.globalFeatures.getValue(ContinoidFeature.SMS) == false)
        assertFalse(reset.state.value.globalFeatures.getValue(ContinoidFeature.CALL_QUIET))
    }
}
