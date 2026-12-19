package dev.continoid.android

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.continoid.android.ui.notificationAppCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class NotificationApplicationsTest {
    @Test
    fun installedAppCanBeDisabledBeforeItsFirstNotification() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val packageName = "example.chat"
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = ApplicationInfo().apply {
                this.packageName = packageName
                nonLocalizedLabel = "Example Chat"
            }
        })
        val settings = ContinoidSettings(context, "Phone")

        assertTrue(settings.state.value.notificationApplications.isEmpty())
        val installed = installedNotificationApplications(context)
        assertEquals("Example Chat", installed[packageName])
        assertFalse(installed.containsKey(context.packageName))
        assertTrue(settings.isNotificationApplicationEnabled(packageName))

        settings.observeNotificationApplication(packageName, installed.getValue(packageName))
        settings.setNotificationApplicationEnabled(packageName, false)
        val reloaded = ContinoidSettings(context, "Phone")
        reloaded.observeNotificationApplication(packageName, "Example Chat")
        assertFalse(reloaded.isNotificationApplicationEnabled(packageName))

        val applications = reloaded.state.value.notificationApplications + installed
        assertEquals(applications.size - 1 to applications.size, notificationAppCounts(applications, reloaded.state.value.disabledNotificationPackages))
        reloaded.setNotificationApplicationEnabled(packageName, true)
        assertTrue(ContinoidSettings(context, "Phone").isNotificationApplicationEnabled(packageName))
    }
}
