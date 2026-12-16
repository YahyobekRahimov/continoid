package dev.continoid.android.routing

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.continoid.android.ContinoidSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class SmartRoutingSettingsTest {
    @Test fun preferenceSurvivesRestartAndForgettingTheDeviceClearsIt() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        context.getSharedPreferences("continoid.settings", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = ContinoidSettings(context, "Phone")
        assertTrue(settings.state.value.smartNotificationRouting)
        assertNull(settings.state.value.preferredNotificationDeviceId)
        settings.setSmartNotificationRouting(false)
        settings.setPreferredNotificationDeviceId("preferred-mac")
        val restored = ContinoidSettings(context, "Phone")
        assertFalse(restored.state.value.smartNotificationRouting)
        assertEquals("preferred-mac", restored.state.value.preferredNotificationDeviceId)
        restored.removeDevice("preferred-mac")
        assertNull(ContinoidSettings(context, "Phone").state.value.preferredNotificationDeviceId)
    }
}
