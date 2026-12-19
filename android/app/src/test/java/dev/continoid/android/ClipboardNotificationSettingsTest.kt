package dev.continoid.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ClipboardNotificationSettingsTest {
    @Test
    fun clipboardNotificationIsOptInAndChoicePersists() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val settings = ContinoidSettings(context, "Phone")
        assertFalse(settings.state.value.clipboardNotificationEnabled)

        settings.setClipboardNotificationEnabled(true)
        assertTrue(settings.state.value.clipboardNotificationEnabled)
        val reloaded = ContinoidSettings(context, "Phone")
        assertTrue(reloaded.state.value.clipboardNotificationEnabled)

        reloaded.setClipboardNotificationEnabled(false)
        assertFalse(reloaded.state.value.clipboardNotificationEnabled)
        assertFalse(ContinoidSettings(context, "Phone").state.value.clipboardNotificationEnabled)
    }
}
