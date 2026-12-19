package dev.continoid.android

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.continoid.android.setup.PermissionCatalog
import dev.continoid.android.setup.PermissionFacts
import dev.continoid.android.setup.PermissionKind
import dev.continoid.android.setup.SetupFeatures
import dev.continoid.android.setup.SetupQuestions
import dev.continoid.android.setup.SetupBundles
import dev.continoid.android.setup.SetupTyped
import dev.continoid.android.setup.SetupSummary
import dev.continoid.android.setup.SetupState
import dev.continoid.android.setup.SummaryItem
import dev.continoid.android.setup.Answers
import dev.continoid.android.setup.SetupFlow
import dev.continoid.android.setup.SetupSetting
import dev.continoid.android.sync.SyncUiState
import dev.continoid.android.ui.SettingsSection
import dev.continoid.android.ui.sampleSettingsState
import dev.continoid.android.ui.search.SearchDevice
import dev.continoid.android.ui.search.SettingsSearchRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Verifies build gates for Debug, Release, and QA variants. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class BuildGatesTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val updateFeedConfigured: Boolean get() = BuildConfig.UPDATE_FEED_BASE_URL.startsWith("https://")

    @Before
    fun clear() {
        listOf("continoid.settings", "continoid.updates").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun versionNameIsValidSemver() {
        assertTrue(BuildConfig.VERSION_NAME, BuildConfig.VERSION_NAME.matches(Regex("""^\d+\.\d+\.\d+.*""")))
        assertTrue(BuildConfig.VERSION_CODE > 0)
    }

    @Test
    fun smsRespectsSavedSettings() {
        context.getSharedPreferences("continoid.settings", Context.MODE_PRIVATE).edit()
            .putBoolean("global.${ContinoidFeature.SMS.key}", true)
            .putBoolean("device.mac.${ContinoidFeature.SMS.key}", true).commit()
        val settings = ContinoidSettings(context, "Phone")
        assertTrue(settings.smsOn())
        assertTrue(settings.isEnabled(ContinoidFeature.SMS, "mac"))
        settings.setGlobal(ContinoidFeature.SMS, enabled = true)
        settings.setForDevice("mac", ContinoidFeature.SMS, true)
        assertEquals(true, settings.state.value.globalFeatures[ContinoidFeature.SMS])
        assertTrue(settings.isEnabled(ContinoidFeature.SMS, "mac"))
        settings.setGlobal(ContinoidFeature.CLIPBOARD, enabled = true)
        assertTrue(settings.isEnabled(ContinoidFeature.CLIPBOARD, "mac"))
    }

    /** Calls window permissions are built in direct GitHub releases. */
    @Test
    fun callsWindowIncludesContactsAndCallLog() {
        assertTrue(BuildGates.contacts)
        assertTrue(BuildGates.callLog)
        val facts = PermissionFacts(sdkInt = 35, labBuild = false, granted = emptySet(), dialerOn = true)
        val kinds = PermissionCatalog.entries(facts).map { it.kind }
        assertTrue(PermissionKind.CALL_LOG in kinds)
        assertTrue(PermissionKind.CONTACTS in kinds)
        assertTrue(PermissionKind.PHONE_CALLS in kinds)
        // The feature itself is in every build, off by default and needing each Mac's own permission.
        val settings = ContinoidSettings(context, "Phone", dev.continoid.android.setup.DefaultsGeneration.FEATURES_ON)
        assertFalse(settings.state.value.globalFeatures[ContinoidFeature.DIALER] == true)
        settings.setGlobal(ContinoidFeature.DIALER, enabled = true)
        assertFalse("on, but this Mac is not allowed yet", settings.isEnabled(ContinoidFeature.DIALER, "mac"))
        settings.setForDevice("mac", ContinoidFeature.DIALER, true)
        assertTrue(settings.isEnabled(ContinoidFeature.DIALER, "mac"))
        assertFalse("another Mac still needs its own", settings.isEnabled(ContinoidFeature.DIALER, "other"))
    }

    @Test
    fun setupAndSettingsOfferBuiltFeatures() {
        assertTrue(SetupFeatures.all.any { it.id == "messages" })
        assertTrue(SetupQuestions.all.any { it.id == "messages" })
        assertTrue(SetupBundles.all.any { it.id == "messages" })
        val state = dev.continoid.android.ui.sampleSettingsState(0L)
        assertTrue(dev.continoid.android.ui.SettingsCard.MESSAGES in dev.continoid.android.ui.cardsOn(dev.continoid.android.ui.SettingsGroup.PHONE, state))
        assertEquals(updateFeedConfigured, dev.continoid.android.ui.SettingsCard.UPDATES in dev.continoid.android.ui.cardsOn(dev.continoid.android.ui.SettingsGroup.APP, state))
        assertTrue(SettingsSection.MESSAGES.built)
        assertEquals(updateFeedConfigured, SettingsSection.UPDATES.built)
    }

    @Test
    fun builtPermissionsAppearInCatalogAndSearch() {
        val catalog = PermissionCatalog.entries(PermissionFacts(35, false, emptySet(), smsOn = true))
        for (kind in listOf(PermissionKind.SMS, PermissionKind.CONTACTS, PermissionKind.INSTALL_PACKAGES)) {
            val expected = if (kind == PermissionKind.INSTALL_PACKAGES) updateFeedConfigured else true
            assertEquals(kind.name, expected, catalog.any { it.kind == kind })
        }
        assertTrue(catalog.any { it.kind == PermissionKind.NOTIFICATION_ACCESS })
        val results = SettingsSearchRegistry.resolve(context, true, SyncUiState(), listOf(SearchDevice("mac", "Test Mac", false)))
        for (id in listOf("permissions.sms", "permissions.contacts", "permissions.install", "messages.switch", "updates.status")) {
            val expected = if (id == "permissions.install" || id == "updates.status") updateFeedConfigured else true
            assertEquals(id, expected, results.any { it.id == id })
        }
        assertFalse(results.any { it.id.startsWith("device.mac.") && it.title == context.getString(R.string.feature_sms) })
        val multipleMacs = SettingsSearchRegistry.resolve(context, true, SyncUiState(), listOf(
            SearchDevice("mac", "Test Mac", false), SearchDevice("other", "Other Mac", false),
        ))
        assertTrue(multipleMacs.any { it.id.startsWith("device.mac.") && it.title == context.getString(R.string.feature_sms) })
    }

    @Test
    fun updaterWithoutAFeedDoesNotCheckOrInstall() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val updater = AppUpdater(context, scope)
            assertEquals(updateFeedConfigured, updater.canUpdate)
            if (!updateFeedConfigured) {
                updater.checkNow()
                updater.commitPrepared()
                updater.install()
                assertFalse(updater.state.value.checking)
                assertFalse(updater.state.value.installing)
                assertEquals(0L, updater.state.value.lastCheckedAt)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun typedAndSavedUpdateChoicesCannotExposeAnUnbuiltUpdater() {
        val chosen = SetupTyped.match("beta and automatic updates")
        assertEquals(updateFeedConfigured, "updates" in chosen)
        assertEquals(updateFeedConfigured, "updates_auto" in chosen)
        val saved = SetupState(answers = mapOf("updates" to Answers.EARLY, "updates_auto" to Answers.YES))
        assertEquals(updateFeedConfigured, SetupSummary.items(saved).filterIsInstance<SummaryItem.Chosen>().any { it.page == "UPDATES" })
        val changes = SetupFlow.startChanges(saved.answers)
        assertEquals(updateFeedConfigured, changes.any { it.setting == SetupSetting.UPDATE_CHANNEL })
        assertEquals(updateFeedConfigured, changes.any { it.setting == SetupSetting.AUTO_UPDATES })
    }

    @Test
    fun startupOnlyProbesInstallPermissionWhenSelfUpdateIsBuilt() {
        val settings = sampleSettingsState(1_000L)
        val noInstallApi = object : ContextWrapper(context) {
            override fun getPackageManager(): PackageManager =
                throw SecurityException("REQUEST_INSTALL_PACKAGES is not declared")
        }
        if (!updateFeedConfigured) {
            val facts = permissionFacts(noInstallApi, settings)
            assertFalse(PermissionKind.INSTALL_PACKAGES in facts.granted)
        } else {
            assertThrows(SecurityException::class.java) { permissionFacts(noInstallApi, settings) }
        }
    }
}
