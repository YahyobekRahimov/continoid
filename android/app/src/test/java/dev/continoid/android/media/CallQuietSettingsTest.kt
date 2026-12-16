package dev.continoid.android.media

import android.app.Application
import android.content.Context
import dev.continoid.android.ContinoidFeature
import dev.continoid.android.ContinoidSettings
import dev.continoid.android.setup.DefaultsGeneration
import dev.continoid.android.sync.SyncFeatureKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CallQuietSettingsTest {
    private val app = RuntimeEnvironment.getApplication()

    @Test fun everyInstallGenerationStartsOffAndOldPeersNeverEnableIt() {
        listOf(DefaultsGeneration.FEATURES_ON, DefaultsGeneration.OFF_UNTIL_CHOSEN).forEach { generation ->
            val settings = ContinoidSettings(app, "Phone", generation)
            assertFalse(settings.isEnabled(ContinoidFeature.CALL_QUIET, null))
            assertFalse(dev.continoid.android.featureEnabledByLegacyPeer(ContinoidFeature.CALL_QUIET))
        }
    }

    @Test fun behaviorChoicesAndExplicitPeerOffSurviveReload() {
        val settings = ContinoidSettings(app, "Phone")
        settings.setGlobal(ContinoidFeature.CALL_QUIET, true)
        settings.setForDevice("mac", ContinoidFeature.CALL_QUIET, false)
        settings.setCallMediaMode(CallMediaMode.MUTE_ONLY)
        settings.setCallMediaRestoration(CallMediaRestoration.LEAVE_AS_IS)
        val restored = ContinoidSettings(app, "Phone")
        assertTrue(restored.isEnabled(ContinoidFeature.CALL_QUIET, null))
        assertFalse(restored.isEnabled(ContinoidFeature.CALL_QUIET, "mac"))
        assertEquals(CallMediaMode.MUTE_ONLY, restored.state.value.callMediaPolicy.mode)
        assertEquals(CallMediaRestoration.LEAVE_AS_IS, restored.state.value.callMediaPolicy.restoration)
    }

    @Test fun sensitiveFeatureAndPoliciesAreNotInGenericSync() {
        assertFalse(SyncFeatureKeys.values.contains(ContinoidFeature.CALL_QUIET))
        assertFalse(dev.continoid.android.sync.SyncKey.entries.any { it.key.contains("quiet") })
    }

    @Test fun malformedSavedChoicesFallBackToTheAgreedDefaults() {
        app.getSharedPreferences("continoid.settings", Context.MODE_PRIVATE).edit()
            .putString("calls.quiet.mode", "bad").putString("calls.quiet.restoration", "bad").commit()
        assertEquals(CallMediaPolicy(), ContinoidSettings(app, "Phone").state.value.callMediaPolicy)
    }

    @Test fun aGlobalOptInDoesNotGrantAPeerAndTheRealPermissionRowExists() {
        val settings = ContinoidSettings(app, "Phone")
        settings.setGlobal(ContinoidFeature.CALL_QUIET, true)
        assertTrue(settings.isEnabled(ContinoidFeature.CALL_QUIET, null))
        assertFalse(settings.isEnabled(ContinoidFeature.CALL_QUIET, "mac"))
        assertTrue(dev.continoid.android.PermissionOrder.flatten().contains(ContinoidFeature.CALL_QUIET))
        settings.setForDevice("mac", ContinoidFeature.CALL_QUIET, true)
        assertTrue(settings.isEnabled(ContinoidFeature.CALL_QUIET, "mac"))
        assertFalse(settings.isEnabled(ContinoidFeature.CALL_QUIET, "another-mac"))
        settings.setForDevice("mac", ContinoidFeature.CALL_QUIET, false)
        assertFalse(settings.isEnabled(ContinoidFeature.CALL_QUIET, "mac"))
        settings.setGlobal(ContinoidFeature.CLIPBOARD, true)
        assertTrue("ordinary missing grants keep their existing defaults", settings.isEnabled(ContinoidFeature.CLIPBOARD, "mac"))
    }

}
