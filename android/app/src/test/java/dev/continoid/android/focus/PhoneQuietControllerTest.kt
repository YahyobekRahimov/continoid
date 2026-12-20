package dev.continoid.android.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneQuietControllerTest {
    private val reqId = "9c3d4e5f-1a2b-4c8d-9e0f-123456789abc"

    @Test fun missedPhoneChangesAreReportedOnceEvenWithoutPolicyAccess() {
        val platform = FakePhoneQuietPlatform(policyAccess = false)
        val broadcasts = mutableListOf<PhoneQuietStatus>()
        val controller = PhoneQuietController(
            platform, InMemoryPhoneQuietStore(), { _, _ -> {} }, clock = { 10_000L },
            onStatusBroadcast = { broadcasts += it },
        )
        // The first refresh can be a reconnect after the system skipped the DND broadcast.
        platform.dndActive = true
        val direct = mutableListOf<PhoneQuietStatus>()
        val initial = controller.refreshFromSystem { direct += it }
        assertTrue(direct.isEmpty())
        assertTrue(initial.dndActive)
        assertFalse(initial.dndAccess)
        assertFalse(initial.dndOwned)
        controller.refreshFromSystem { direct += it }
        assertEquals(listOf(initial), direct)
        assertEquals(listOf(initial), broadcasts)

        platform.dndActive = false
        controller.refreshFromSystem()
        assertFalse(broadcasts.last().dndActive)
        for (mode in listOf(RingerMode.SILENT, RingerMode.VIBRATE, RingerMode.NORMAL)) {
            platform.ringer = mode
            controller.refreshFromSystem()
            controller.refreshFromSystem()
            assertEquals(mode, broadcasts.last().ringerMode)
            assertFalse(broadcasts.last().silenceOwned)
        }
        assertEquals(5, broadcasts.size)
    }

    @Test fun recheckingTimersDoesNotBroadcastTicksAndRespectsManualRingerChanges() {
        var now = 1_000L
        val platform = FakePhoneQuietPlatform()
        val broadcasts = mutableListOf<PhoneQuietStatus>()
        val controller = PhoneQuietController(
            platform, InMemoryPhoneQuietStore(), { _, _ -> {} }, clock = { now },
            onStatusBroadcast = { broadcasts += it },
        )
        controller.handleSet("mac", PhoneQuietSetRequest(reqId, QuietTarget.SILENCE, QuietAction.ON,
            mode = SilenceMode.VIBRATE, durationSeconds = 60), true)
        now += 5_000L
        assertEquals(55_000L, controller.refreshFromSystem().silenceRemainingMs)
        assertEquals(1, broadcasts.size)
        platform.ringer = RingerMode.SILENT
        controller.refreshFromSystem()
        assertEquals(2, broadcasts.size)
        assertFalse(broadcasts.last().silenceOwned)
        assertFalse(QuietTarget.SILENCE in platform.alarms)
        assertNull(broadcasts.last().silenceRemainingMs)
    }

    @Test fun dndPermissionAndOwnershipRulesRespectPreExistingUserDnd() {
        var now = 1_000L
        var wall = 10_000L
        val platform = FakePhoneQuietPlatform(policyAccess = false, dndActive = false)
        val store = InMemoryPhoneQuietStore()
        val broadcasts = mutableListOf<PhoneQuietStatus>()
        val tasks = mutableMapOf<Int, () -> Unit>()
        var nextTaskId = 0
        val controller = PhoneQuietController(
            platform = platform,
            store = store,
            scheduler = { _, task ->
                val id = ++nextTaskId
                tasks[id] = task
                ({ tasks.remove(id); Unit })
            },
            clock = { now },
            wallClock = { wall },
            onStatusBroadcast = { broadcasts += it },
        )

        // Without policy access -> permission_required.
        val noAccess = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.ON), true)
        assertEquals(QuietResultStatus.REFUSED, noAccess.status)
        assertEquals(QuietRefusalReason.PERMISSION_REQUIRED, noAccess.reason)

        // With policy access when user already turned DND on -> done, but does NOT take ownership.
        platform.policyAccess = true
        platform.dndActive = true
        controller.refreshFromSystem()
        val alreadyOn = controller.handleSet(
            "mac-1",
            PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.ON, durationSeconds = 60),
            true,
        )
        assertEquals(QuietResultStatus.DONE, alreadyOn.status)
        assertFalse(controller.currentStatus().dndOwned)
        controller.releaseOwned()
        assertTrue(platform.dndActive)

        // Turn user's DND off explicitly -> done.
        val off = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.OFF), true)
        assertEquals(QuietResultStatus.DONE, off.status)
        assertFalse(platform.dndActive)

        // Turn DND on timed 120s when currently off -> owns it & expires back off.
        val timed = controller.handleSet(
            "mac-1",
            PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.ON, durationSeconds = 120),
            true,
        )
        assertEquals(QuietResultStatus.DONE, timed.status)
        assertTrue(platform.dndActive)
        assertTrue(controller.currentStatus().dndOwned)
        assertEquals(120_000L, controller.currentStatus().dndRemainingMs)
        assertEquals(now + 120_000L, platform.alarms[QuietTarget.DND])

        now += 120_000L
        wall += 120_000L
        controller.onExpired(QuietTarget.DND)
        assertFalse(platform.dndActive)
        assertFalse(controller.currentStatus().dndOwned)
        assertNull(controller.currentStatus().dndRemainingMs)
        assertFalse(QuietTarget.DND in platform.alarms)
        assertTrue(broadcasts.last().let { !it.dndActive && !it.dndOwned })
    }

    @Test fun silenceVibrateWorksWithoutPolicyAccessWhileSilentRequiresAccess() {
        val now = 2_000L
        val platform = FakePhoneQuietPlatform(policyAccess = false, ringer = RingerMode.NORMAL)
        val store = InMemoryPhoneQuietStore()
        val controller = PhoneQuietController(
            platform = platform,
            store = store,
            scheduler = { _, _ -> {} },
            clock = { now },
            wallClock = { now },
        )

        // Silent requires policy access.
        val silentDenied = controller.handleSet(
            "mac-1",
            PhoneQuietSetRequest(reqId, QuietTarget.SILENCE, QuietAction.ON, mode = SilenceMode.SILENT),
            true,
        )
        assertEquals(QuietResultStatus.REFUSED, silentDenied.status)
        assertEquals(QuietRefusalReason.PERMISSION_REQUIRED, silentDenied.reason)

        // Vibrate works without policy access and saves NORMAL to restore.
        val vibOn = controller.handleSet(
            "mac-1",
            PhoneQuietSetRequest(reqId, QuietTarget.SILENCE, QuietAction.ON, mode = SilenceMode.VIBRATE, durationSeconds = 30),
            true,
        )
        assertEquals(QuietResultStatus.DONE, vibOn.status)
        assertEquals(RingerMode.VIBRATE, platform.ringer)
        assertTrue(controller.currentStatus().silenceOwned)

        // Turning off restores NORMAL even without policy access.
        val vibOff = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.SILENCE, QuietAction.OFF), true)
        assertEquals(QuietResultStatus.DONE, vibOff.status)
        assertEquals(RingerMode.NORMAL, platform.ringer)
        assertFalse(controller.currentStatus().silenceOwned)

        // If user started in SILENT without policy access, turning off cannot leave SILENT -> permission_required.
        platform.ringer = RingerMode.SILENT
        val leaveSilentDenied = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.SILENCE, QuietAction.OFF), true)
        assertEquals(QuietResultStatus.REFUSED, leaveSilentDenied.status)
        assertEquals(QuietRefusalReason.PERMISSION_REQUIRED, leaveSilentDenied.reason)
    }

    @Test fun silenceRestoresPreviousVibrateModeOnExpiry() {
        var now = 5_000L
        val platform = FakePhoneQuietPlatform(policyAccess = true, ringer = RingerMode.VIBRATE)
        val store = InMemoryPhoneQuietStore()
        val controller = PhoneQuietController(platform, store, { _, _ -> {} }, clock = { now }, wallClock = { now })

        val on = controller.handleSet(
            "mac-1",
            PhoneQuietSetRequest(reqId, QuietTarget.SILENCE, QuietAction.ON, mode = SilenceMode.SILENT, durationSeconds = 60),
            true,
        )
        assertEquals(QuietResultStatus.DONE, on.status)
        assertEquals(RingerMode.SILENT, platform.ringer)
        assertTrue(controller.currentStatus().silenceOwned)

        now += 60_000L
        controller.onExpired(QuietTarget.SILENCE)
        assertEquals(RingerMode.VIBRATE, platform.ringer)
        assertFalse(controller.currentStatus().silenceOwned)
    }

    @Test fun manualPhoneOverrideOutsideEchoWindowDropsOwnershipAndCancelsTimer() {
        var now = 1_000L
        val platform = FakePhoneQuietPlatform(policyAccess = true, dndActive = false, ringer = RingerMode.NORMAL)
        val store = InMemoryPhoneQuietStore()
        val broadcasts = mutableListOf<PhoneQuietStatus>()
        var timerCancelled = false
        val controller = PhoneQuietController(
            platform = platform,
            store = store,
            scheduler = { _, _ -> ({ timerCancelled = true }) },
            clock = { now },
            wallClock = { now },
            onStatusBroadcast = { broadcasts += it },
        )

        controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.ON, durationSeconds = 300), true)
        assertTrue(controller.currentStatus().dndOwned)

        // Stale platform echo within ECHO_WINDOW_MS must NOT drop ownership.
        now += 200L
        platform.dndActive = false
        controller.refreshFromSystem()
        assertTrue(controller.currentStatus().dndOwned)
        assertFalse(timerCancelled)

        // Once outside ECHO_WINDOW_MS, manual override on phone drops ownership & cancels timer/alarm.
        now += PhoneQuietController.ECHO_WINDOW_MS
        platform.dndActive = false
        controller.refreshFromSystem()
        assertFalse(controller.currentStatus().dndOwned)
        assertTrue(timerCancelled)
        assertFalse(QuietTarget.DND in platform.alarms)
        assertFalse(broadcasts.last().dndActive)
        assertFalse(broadcasts.last().dndOwned)
    }

    @Test fun persistedJournalReconcilesUnexpiredAndExpiredTimersAcrossRestart() {
        val now = 1_000L
        var wall = 100_000L
        val platform = FakePhoneQuietPlatform(policyAccess = true, dndActive = false, ringer = RingerMode.NORMAL)
        val store = InMemoryPhoneQuietStore()

        val first = PhoneQuietController(platform, store, { _, _ -> {} }, clock = { now }, wallClock = { wall })
        first.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.ON, durationSeconds = 120), true)
        first.handleSet(
            "mac-1",
            PhoneQuietSetRequest(reqId, QuietTarget.SILENCE, QuietAction.ON, mode = SilenceMode.SILENT, durationSeconds = 60),
            true,
        )

        // Simulate restart 70s later: silence (60s) should expire immediately, DND (120s) resumes with ~50s left.
        wall += 70_000L
        val recovered = PhoneQuietController(platform, store, { _, _ -> {} }, clock = { now + 500L }, wallClock = { wall })
        val status = recovered.currentStatus()
        assertTrue(status.dndActive)
        assertTrue(status.dndOwned)
        assertEquals(50_000L, status.dndRemainingMs)
        assertFalse(status.silenceOwned)
        assertEquals(RingerMode.NORMAL, platform.ringer)
    }

    @Test fun rateLimitsToFiveValidRequestsInTenSecondsPerMac() {
        var now = 10_000L
        val platform = FakePhoneQuietPlatform(policyAccess = true)
        val controller = PhoneQuietController(platform, InMemoryPhoneQuietStore(), { _, _ -> {} }, clock = { now }, wallClock = { now })

        repeat(PhoneQuietLimits.RATE_LIMIT_MAX_REQUESTS) {
            val res = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.OFF), true)
            assertEquals("request $it", QuietResultStatus.DONE, res.status)
        }
        val blocked = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.OFF), true)
        assertEquals(QuietResultStatus.REFUSED, blocked.status)
        assertEquals(QuietRefusalReason.RATE_LIMITED, blocked.reason)

        // Separate Mac is not rate-limited by mac-1.
        val otherMac = controller.handleSet("mac-2", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.OFF), true)
        assertEquals(QuietResultStatus.DONE, otherMac.status)

        // Disabled feature immediately refuses as disabled without touching state.
        val disabled = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.ON), false)
        assertEquals(QuietResultStatus.REFUSED, disabled.status)
        assertEquals(QuietRefusalReason.DISABLED, disabled.reason)

        // Window expires after 10s.
        now += PhoneQuietLimits.RATE_LIMIT_WINDOW_MS + 1L
        val allowedAgain = controller.handleSet("mac-1", PhoneQuietSetRequest(reqId, QuietTarget.DND, QuietAction.ON), true)
        assertEquals(QuietResultStatus.DONE, allowedAgain.status)
        assertTrue(controller.currentStatus().dndOwned)

        // Forget last Mac releases owned DND.
        controller.forget("mac-1", stillAvailableElsewhere = false)
        assertFalse(platform.dndActive)
        assertFalse(controller.currentStatus().dndOwned)
    }

    private class FakePhoneQuietPlatform(
        var policyAccess: Boolean = true,
        var dndActive: Boolean = false,
        var ringer: RingerMode = RingerMode.NORMAL,
    ) : PhoneQuietPlatform {
        val alarms = mutableMapOf<QuietTarget, Long>()

        override fun hasPolicyAccess(): Boolean = policyAccess
        override fun isDndActive(): Boolean = dndActive
        override fun setDndEnabled(enabled: Boolean): Boolean {
            if (!policyAccess) return false
            dndActive = enabled
            return true
        }
        override fun ringerMode(): RingerMode = ringer
        override fun setRingerMode(mode: RingerMode): Boolean {
            if ((mode == RingerMode.SILENT || ringer == RingerMode.SILENT) && !policyAccess) return false
            ringer = mode
            return true
        }
        override fun scheduleAlarm(target: QuietTarget, triggerAtElapsedMs: Long) {
            alarms[target] = triggerAtElapsedMs
        }
        override fun cancelAlarm(target: QuietTarget) {
            alarms.remove(target)
        }
    }

    private class InMemoryPhoneQuietStore : PhoneQuietStore {
        private var state: PersistedPhoneQuietState? = null
        override fun load(): PersistedPhoneQuietState? = state
        override fun save(state: PersistedPhoneQuietState) {
            this.state = if (!state.dndOwned && !state.silenceOwned) null else state
        }
    }
}
