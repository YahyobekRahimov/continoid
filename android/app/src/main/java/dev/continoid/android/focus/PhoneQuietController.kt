package dev.continoid.android.focus

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.util.AtomicFile
import dev.continoid.android.ContinoidLogging
import dev.continoid.android.LogCategory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

typealias PhoneQuietScheduler = (delayMs: Long, task: () -> Unit) -> () -> Unit

interface PhoneQuietPlatform {
    fun hasPolicyAccess(): Boolean
    fun isDndActive(): Boolean
    fun setDndEnabled(enabled: Boolean): Boolean
    fun ringerMode(): RingerMode
    fun setRingerMode(mode: RingerMode): Boolean
    fun scheduleAlarm(target: QuietTarget, triggerAtElapsedMs: Long)
    fun cancelAlarm(target: QuietTarget)
}

data class PersistedPhoneQuietState(
    val dndOwned: Boolean = false,
    val dndDeadlineWallMs: Long? = null,
    val silenceOwned: Boolean = false,
    val silenceDeadlineWallMs: Long? = null,
    val silencePreviousMode: RingerMode? = null,
    val silenceExpectedMode: RingerMode? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("dndOwned", dndOwned)
        .apply { dndDeadlineWallMs?.let { put("dndDeadlineWallMs", it) } }
        .put("silenceOwned", silenceOwned)
        .apply { silenceDeadlineWallMs?.let { put("silenceDeadlineWallMs", it) } }
        .apply { silencePreviousMode?.let { put("silencePreviousMode", it.wire) } }
        .apply { silenceExpectedMode?.let { put("silenceExpectedMode", it.wire) } }

    companion object {
        fun fromJson(obj: JSONObject): PersistedPhoneQuietState = PersistedPhoneQuietState(
            dndOwned = obj.optBoolean("dndOwned", false),
            dndDeadlineWallMs = if (obj.has("dndDeadlineWallMs") && !obj.isNull("dndDeadlineWallMs")) obj.optLong("dndDeadlineWallMs") else null,
            silenceOwned = obj.optBoolean("silenceOwned", false),
            silenceDeadlineWallMs = if (obj.has("silenceDeadlineWallMs") && !obj.isNull("silenceDeadlineWallMs")) obj.optLong("silenceDeadlineWallMs") else null,
            silencePreviousMode = (obj.opt("silencePreviousMode") as? String)?.let(RingerMode::fromWire),
            silenceExpectedMode = (obj.opt("silenceExpectedMode") as? String)?.let(RingerMode::fromWire),
        )
    }
}

interface PhoneQuietStore {
    fun load(): PersistedPhoneQuietState?
    fun save(state: PersistedPhoneQuietState)
}

class AndroidPhoneQuietStore(private val file: File) : PhoneQuietStore {
    override fun load(): PersistedPhoneQuietState? {
        if (!file.exists()) return null
        return runCatching {
            val bytes = AtomicFile(file).readFully()
            val obj = JSONObject(bytes.toString(Charsets.UTF_8))
            PersistedPhoneQuietState.fromJson(obj)
        }.getOrNull()
    }

    override fun save(state: PersistedPhoneQuietState) {
        val atomic = AtomicFile(file)
        if (!state.dndOwned && !state.silenceOwned) {
            runCatching { atomic.delete() }
            return
        }
        val bytes = state.toJson().toString().toByteArray(Charsets.UTF_8)
        runCatching {
            file.parentFile?.mkdirs()
            val out = atomic.startWrite()
            try {
                out.write(bytes)
                atomic.finishWrite(out)
            } catch (error: Throwable) {
                atomic.failWrite(out)
                throw error
            }
        }
    }
}

class AndroidPhoneQuietPlatform(context: Context) : PhoneQuietPlatform {
    private val appContext = context.applicationContext
    private val notificationManager: NotificationManager? by lazy {
        appContext.getSystemService(NotificationManager::class.java)
    }
    private val audioManager: AudioManager? by lazy {
        appContext.getSystemService(AudioManager::class.java)
    }
    private val alarmManager: AlarmManager? by lazy {
        appContext.getSystemService(AlarmManager::class.java)
    }

    override fun hasPolicyAccess(): Boolean =
        runCatching { notificationManager?.isNotificationPolicyAccessGranted == true }.getOrDefault(false)

    override fun isDndActive(): Boolean =
        runCatching {
            notificationManager?.let { it.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL } == true
        }.getOrDefault(false)

    override fun setDndEnabled(enabled: Boolean): Boolean {
        val manager = notificationManager ?: return false
        if (!runCatching { manager.isNotificationPolicyAccessGranted }.getOrDefault(false)) return false
        return runCatching {
            manager.setInterruptionFilter(
                if (enabled) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else NotificationManager.INTERRUPTION_FILTER_ALL,
            )
            true
        }.getOrDefault(false)
    }

    override fun ringerMode(): RingerMode {
        val raw = runCatching { audioManager?.ringerMode }.getOrNull()
        return when (raw) {
            AudioManager.RINGER_MODE_SILENT -> RingerMode.SILENT
            AudioManager.RINGER_MODE_VIBRATE -> RingerMode.VIBRATE
            else -> RingerMode.NORMAL
        }
    }

    override fun setRingerMode(mode: RingerMode): Boolean {
        val manager = audioManager ?: return false
        val target = when (mode) {
            RingerMode.SILENT -> AudioManager.RINGER_MODE_SILENT
            RingerMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
            RingerMode.NORMAL -> AudioManager.RINGER_MODE_NORMAL
        }
        return runCatching {
            manager.ringerMode = target
            true
        }.getOrDefault(false)
    }

    override fun scheduleAlarm(target: QuietTarget, triggerAtElapsedMs: Long) {
        val alarms = alarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            appContext,
            alarmRequestCode(target),
            alarmIntent(appContext, target),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAtElapsedMs, pi)
        }
    }

    override fun cancelAlarm(target: QuietTarget) {
        val alarms = alarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            appContext,
            alarmRequestCode(target),
            alarmIntent(appContext, target),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        runCatching {
            alarms.cancel(pi)
            pi.cancel()
        }
    }

    companion object {
        const val FILE_NAME = "phone-quiet-state.json"

        private fun alarmRequestCode(target: QuietTarget): Int = when (target) {
            QuietTarget.DND -> 7401
            QuietTarget.SILENCE -> 7402
        }

        private fun alarmIntent(context: Context, target: QuietTarget): Intent =
            Intent(context, PhoneQuietAlarmReceiver::class.java)
                .setAction(PhoneQuietAlarmReceiver.ACTION_EXPIRE)
                .putExtra(PhoneQuietAlarmReceiver.EXTRA_TARGET, target.wire)
    }
}

fun coroutinePhoneQuietScheduler(scope: CoroutineScope): PhoneQuietScheduler = { delayMs, task ->
    val job: Job = scope.launch {
        delay(delayMs)
        task()
    }
    ({ job.cancel() })
}

/**
 * Owns DND and ringer silence changes requested by paired Macs (`phone_quiet_draft1`), optional
 * duration timers surviving transient disconnects, manual local override detection, per-Mac rate
 * limiting, and safe restoration so pre-existing user DND/ringer states are never clobbered.
 */
class PhoneQuietController(
    private val platform: PhoneQuietPlatform,
    private val store: PhoneQuietStore,
    private val scheduler: PhoneQuietScheduler,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val onStatusBroadcast: (PhoneQuietStatus) -> Unit = {},
) {
    private data class SnapshotSignature(
        val dndAccess: Boolean,
        val dndActive: Boolean,
        val dndOwned: Boolean,
        val dndDeadlineElapsedMs: Long?,
        val ringerMode: RingerMode,
        val silenceOwned: Boolean,
        val silenceDeadlineElapsedMs: Long?,
    )

    private var dndOwned = false
    private var dndDeadlineElapsedMs: Long? = null
    private var dndDeadlineWallMs: Long? = null
    private var dndTimerCancel: (() -> Unit)? = null
    private var dndExpectedActive: Boolean? = null
    private var dndEchoUntilMs = 0L

    private var silenceOwned = false
    private var silenceDeadlineElapsedMs: Long? = null
    private var silenceDeadlineWallMs: Long? = null
    private var silencePreviousMode: RingerMode? = null
    private var silenceExpectedMode: RingerMode? = null
    private var silenceTimerCancel: (() -> Unit)? = null
    private var silenceEchoUntilMs = 0L

    private val requestTimesByDevice = HashMap<String, ArrayDeque<Long>>()
    private var lastSignature: SnapshotSignature? = null

    private val _status = MutableStateFlow(currentStatus())
    val status: StateFlow<PhoneQuietStatus> = _status.asStateFlow()

    init {
        reconcileOnStart()
    }

    private fun reconcileOnStart() {
        val loaded = store.load() ?: run {
            synchronized(this) {
                val now = clock()
                _status.value = buildStatusLocked(now)
                lastSignature = signatureLocked(now)
            }
            return
        }
        val nowElapsed = clock()
        val nowWall = wallClock()
        var changed = false

        synchronized(this) {
            if (loaded.dndOwned) {
                if (!platform.isDndActive()) {
                    changed = true
                } else {
                    val wallDeadline = loaded.dndDeadlineWallMs
                    if (wallDeadline != null) {
                        val remaining = (wallDeadline - nowWall).coerceAtMost(PhoneQuietLimits.MAX_REMAINING_MS)
                        if (remaining <= 0L) {
                            if (platform.hasPolicyAccess() && platform.setDndEnabled(false)) {
                                dndExpectedActive = false
                                dndEchoUntilMs = nowElapsed + ECHO_WINDOW_MS
                            }
                            platform.cancelAlarm(QuietTarget.DND)
                            changed = true
                        } else {
                            dndOwned = true
                            dndExpectedActive = true
                            dndDeadlineWallMs = wallDeadline
                            val elapsedDeadline = nowElapsed + remaining
                            dndDeadlineElapsedMs = elapsedDeadline
                            scheduleDndTimerLocked(remaining, elapsedDeadline)
                        }
                    } else {
                        dndOwned = true
                        dndExpectedActive = true
                    }
                }
            }

            if (loaded.silenceOwned) {
                val actualRinger = platform.ringerMode()
                val expectedRinger = loaded.silenceExpectedMode
                if (expectedRinger != null && actualRinger != expectedRinger) {
                    platform.cancelAlarm(QuietTarget.SILENCE)
                    changed = true
                } else {
                    val restoreTo = loaded.silencePreviousMode ?: RingerMode.NORMAL
                    val wallDeadline = loaded.silenceDeadlineWallMs
                    if (wallDeadline != null) {
                        val remaining = (wallDeadline - nowWall).coerceAtMost(PhoneQuietLimits.MAX_REMAINING_MS)
                        if (remaining <= 0L) {
                            if (actualRinger != restoreTo &&
                                (actualRinger != RingerMode.SILENT || restoreTo == RingerMode.SILENT || platform.hasPolicyAccess())
                            ) {
                                if (platform.setRingerMode(restoreTo)) {
                                    silenceExpectedMode = restoreTo
                                    silenceEchoUntilMs = nowElapsed + ECHO_WINDOW_MS
                                }
                            }
                            platform.cancelAlarm(QuietTarget.SILENCE)
                            changed = true
                        } else {
                            silenceOwned = true
                            silencePreviousMode = restoreTo
                            silenceExpectedMode = expectedRinger ?: actualRinger
                            silenceDeadlineWallMs = wallDeadline
                            val elapsedDeadline = nowElapsed + remaining
                            silenceDeadlineElapsedMs = elapsedDeadline
                            scheduleSilenceTimerLocked(remaining, elapsedDeadline)
                        }
                    } else {
                        silenceOwned = true
                        silencePreviousMode = restoreTo
                        silenceExpectedMode = expectedRinger ?: actualRinger
                    }
                }
            }

            if (changed) persistLocked()
            val updated = buildStatusLocked(nowElapsed)
            _status.value = updated
            lastSignature = signatureLocked(nowElapsed)
        }
    }

    data class SetOutcome(val result: PhoneQuietResult, val updatedStatus: PhoneQuietStatus?)

    @Synchronized
    fun currentStatus(): PhoneQuietStatus = buildStatusLocked(clock())

    fun handleSet(
        deviceId: String,
        request: PhoneQuietSetRequest,
        featureAllowed: Boolean,
    ): PhoneQuietResult {
        val outcome = handleSetWithStatus(deviceId, request, featureAllowed)
        outcome.updatedStatus?.let(onStatusBroadcast)
        return outcome.result
    }

    fun handleSetWithStatus(
        deviceId: String,
        request: PhoneQuietSetRequest,
        featureAllowed: Boolean,
    ): SetOutcome {
        if (!featureAllowed) {
            return SetOutcome(
                PhoneQuietResult(request.requestId, request.target, QuietResultStatus.REFUSED, QuietRefusalReason.DISABLED),
                null,
            )
        }

        var broadcastStatus: PhoneQuietStatus? = null
        val result = synchronized(this) {
            val now = clock()
            val timestamps = requestTimesByDevice.getOrPut(deviceId) { ArrayDeque() }
            val cutoff = now - PhoneQuietLimits.RATE_LIMIT_WINDOW_MS
            while (timestamps.isNotEmpty() && timestamps.first() <= cutoff) timestamps.removeFirst()
            if (timestamps.size >= PhoneQuietLimits.RATE_LIMIT_MAX_REQUESTS) {
                return@synchronized PhoneQuietResult(
                    request.requestId,
                    request.target,
                    QuietResultStatus.REFUSED,
                    QuietRefusalReason.RATE_LIMITED,
                )
            }
            timestamps.addLast(now)

            when (request.target) {
                QuietTarget.DND -> handleDndSetLocked(request, now)
                QuietTarget.SILENCE -> handleSilenceSetLocked(request, now)
            }.also { outcome ->
                if (outcome.status == QuietResultStatus.DONE) {
                    val snapshot = buildStatusLocked(now)
                    _status.value = snapshot
                    lastSignature = signatureLocked(now)
                    broadcastStatus = snapshot
                }
            }
        }
        return SetOutcome(result, broadcastStatus)
    }

    private fun handleDndSetLocked(request: PhoneQuietSetRequest, now: Long): PhoneQuietResult {
        if (!platform.hasPolicyAccess()) {
            return PhoneQuietResult(request.requestId, QuietTarget.DND, QuietResultStatus.REFUSED, QuietRefusalReason.PERMISSION_REQUIRED)
        }
        return when (request.action) {
            QuietAction.ON -> {
                val active = platform.isDndActive()
                if (!active) {
                    if (!platform.setDndEnabled(true)) {
                        return PhoneQuietResult(request.requestId, QuietTarget.DND, QuietResultStatus.REFUSED, QuietRefusalReason.FAILED)
                    }
                    dndOwned = true
                    dndExpectedActive = true
                    dndEchoUntilMs = now + ECHO_WINDOW_MS
                }
                if (dndOwned) {
                    updateDndTimerLocked(request.durationSeconds, now)
                }
                persistLocked()
                PhoneQuietResult(request.requestId, QuietTarget.DND, QuietResultStatus.DONE)
            }

            QuietAction.OFF -> {
                if (platform.isDndActive()) {
                    if (!platform.setDndEnabled(false)) {
                        return PhoneQuietResult(request.requestId, QuietTarget.DND, QuietResultStatus.REFUSED, QuietRefusalReason.FAILED)
                    }
                }
                clearDndOwnershipLocked()
                dndExpectedActive = false
                dndEchoUntilMs = now + ECHO_WINDOW_MS
                persistLocked()
                PhoneQuietResult(request.requestId, QuietTarget.DND, QuietResultStatus.DONE)
            }
        }
    }

    private fun handleSilenceSetLocked(request: PhoneQuietSetRequest, now: Long): PhoneQuietResult {
        val currentMode = platform.ringerMode()
        return when (request.action) {
            QuietAction.ON -> {
                val desiredMode = if (request.mode == SilenceMode.VIBRATE) RingerMode.VIBRATE else RingerMode.SILENT
                if ((desiredMode == RingerMode.SILENT || currentMode == RingerMode.SILENT) && !platform.hasPolicyAccess()) {
                    return PhoneQuietResult(request.requestId, QuietTarget.SILENCE, QuietResultStatus.REFUSED, QuietRefusalReason.PERMISSION_REQUIRED)
                }
                if (!silenceOwned) {
                    if (currentMode != desiredMode) {
                        if (!platform.setRingerMode(desiredMode)) {
                            return PhoneQuietResult(request.requestId, QuietTarget.SILENCE, QuietResultStatus.REFUSED, QuietRefusalReason.FAILED)
                        }
                        silenceOwned = true
                        silencePreviousMode = currentMode
                        silenceExpectedMode = desiredMode
                        silenceEchoUntilMs = now + ECHO_WINDOW_MS
                    }
                } else if (currentMode != desiredMode) {
                    if (!platform.setRingerMode(desiredMode)) {
                        return PhoneQuietResult(request.requestId, QuietTarget.SILENCE, QuietResultStatus.REFUSED, QuietRefusalReason.FAILED)
                    }
                    silenceExpectedMode = desiredMode
                    silenceEchoUntilMs = now + ECHO_WINDOW_MS
                }
                if (silenceOwned) {
                    updateSilenceTimerLocked(request.durationSeconds, now)
                }
                persistLocked()
                PhoneQuietResult(request.requestId, QuietTarget.SILENCE, QuietResultStatus.DONE)
            }

            QuietAction.OFF -> {
                val restoreMode = if (silenceOwned) (silencePreviousMode ?: RingerMode.NORMAL) else RingerMode.NORMAL
                if (currentMode == RingerMode.SILENT && restoreMode != RingerMode.SILENT && !platform.hasPolicyAccess()) {
                    return PhoneQuietResult(request.requestId, QuietTarget.SILENCE, QuietResultStatus.REFUSED, QuietRefusalReason.PERMISSION_REQUIRED)
                }
                if (currentMode != restoreMode) {
                    if (!platform.setRingerMode(restoreMode)) {
                        return PhoneQuietResult(request.requestId, QuietTarget.SILENCE, QuietResultStatus.REFUSED, QuietRefusalReason.FAILED)
                    }
                }
                clearSilenceOwnershipLocked()
                silenceExpectedMode = restoreMode
                silenceEchoUntilMs = now + ECHO_WINDOW_MS
                persistLocked()
                PhoneQuietResult(request.requestId, QuietTarget.SILENCE, QuietResultStatus.DONE)
            }
        }
    }

    fun onExpired(target: QuietTarget) {
        var broadcastStatus: PhoneQuietStatus?
        synchronized(this) {
            val now = clock()
            when (target) {
                QuietTarget.DND -> {
                    val deadline = dndDeadlineElapsedMs
                    if (!dndOwned || deadline == null) return
                    if (now < deadline) {
                        scheduleDndTimerLocked(deadline - now, deadline)
                        return
                    }
                    clearDndOwnershipLocked()
                    if (platform.isDndActive() && platform.hasPolicyAccess()) {
                        if (platform.setDndEnabled(false)) {
                            dndExpectedActive = false
                            dndEchoUntilMs = now + ECHO_WINDOW_MS
                        }
                    } else {
                        dndExpectedActive = null
                    }
                    persistLocked()
                    ContinoidLogging.i(LogCategory.GENERAL, "FOCUS phone quiet DND timer expired")
                }

                QuietTarget.SILENCE -> {
                    val deadline = silenceDeadlineElapsedMs
                    if (!silenceOwned || deadline == null) return
                    if (now < deadline) {
                        scheduleSilenceTimerLocked(deadline - now, deadline)
                        return
                    }
                    val restoreMode = silencePreviousMode ?: RingerMode.NORMAL
                    val actualMode = platform.ringerMode()
                    clearSilenceOwnershipLocked()
                    if (actualMode != restoreMode &&
                        (actualMode != RingerMode.SILENT || restoreMode == RingerMode.SILENT || platform.hasPolicyAccess())
                    ) {
                        if (platform.setRingerMode(restoreMode)) {
                            silenceExpectedMode = restoreMode
                            silenceEchoUntilMs = now + ECHO_WINDOW_MS
                        }
                    } else {
                        silenceExpectedMode = null
                    }
                    persistLocked()
                    ContinoidLogging.i(LogCategory.GENERAL, "FOCUS phone quiet silence timer expired")
                }
            }
            val updated = buildStatusLocked(now)
            _status.value = updated
            lastSignature = signatureLocked(now)
            broadcastStatus = updated
        }
        broadcastStatus?.let(onStatusBroadcast)
    }

    fun onInterruptionFilterChanged() {
        var broadcastStatus: PhoneQuietStatus? = null
        synchronized(this) {
            val now = clock()
            val actual = platform.isDndActive()
            val expected = dndExpectedActive
            if (dndOwned) {
                if (expected == actual) {
                    dndEchoUntilMs = 0L
                } else if (now >= dndEchoUntilMs) {
                    clearDndOwnershipLocked()
                    dndExpectedActive = null
                    persistLocked()
                }
            } else if (expected != null && (expected == actual || now >= dndEchoUntilMs)) {
                dndEchoUntilMs = 0L
                if (actual != expected) dndExpectedActive = null
            }
            val sig = signatureLocked(now)
            if (sig != lastSignature) {
                val updated = buildStatusLocked(now)
                _status.value = updated
                lastSignature = sig
                broadcastStatus = updated
            }
        }
        broadcastStatus?.let(onStatusBroadcast)
    }

    fun onRingerModeChanged() {
        var broadcastStatus: PhoneQuietStatus? = null
        synchronized(this) {
            val now = clock()
            val actual = platform.ringerMode()
            val expected = silenceExpectedMode
            if (silenceOwned) {
                if (expected == actual) {
                    silenceEchoUntilMs = 0L
                } else if (now >= silenceEchoUntilMs) {
                    clearSilenceOwnershipLocked()
                    silenceExpectedMode = null
                    persistLocked()
                }
            } else if (expected != null && (expected == actual || now >= silenceEchoUntilMs)) {
                silenceEchoUntilMs = 0L
                if (actual != expected) silenceExpectedMode = null
            }
            val sig = signatureLocked(now)
            if (sig != lastSignature) {
                val updated = buildStatusLocked(now)
                _status.value = updated
                lastSignature = sig
                broadcastStatus = updated
            }
        }
        broadcastStatus?.let(onStatusBroadcast)
    }

    fun refreshPermission() {
        var broadcastStatus: PhoneQuietStatus? = null
        synchronized(this) {
            val now = clock()
            val sig = signatureLocked(now)
            if (sig != lastSignature) {
                val updated = buildStatusLocked(now)
                _status.value = updated
                lastSignature = sig
                broadcastStatus = updated
            }
        }
        broadcastStatus?.let(onStatusBroadcast)
    }

    fun forget(deviceId: String, stillAvailableElsewhere: Boolean) {
        synchronized(this) {
            requestTimesByDevice.remove(deviceId)
        }
        if (!stillAvailableElsewhere) releaseOwned()
    }

    fun releaseOwned() {
        var broadcastStatus: PhoneQuietStatus?
        synchronized(this) {
            if (!dndOwned && !silenceOwned) return
            val now = clock()
            if (dndOwned) {
                clearDndOwnershipLocked()
                if (platform.isDndActive() && platform.hasPolicyAccess()) {
                    if (platform.setDndEnabled(false)) {
                        dndExpectedActive = false
                        dndEchoUntilMs = now + ECHO_WINDOW_MS
                    }
                } else {
                    dndExpectedActive = null
                }
            }
            if (silenceOwned) {
                val restoreMode = silencePreviousMode ?: RingerMode.NORMAL
                val actualMode = platform.ringerMode()
                clearSilenceOwnershipLocked()
                if (actualMode != restoreMode &&
                    (actualMode != RingerMode.SILENT || restoreMode == RingerMode.SILENT || platform.hasPolicyAccess())
                ) {
                    if (platform.setRingerMode(restoreMode)) {
                        silenceExpectedMode = restoreMode
                        silenceEchoUntilMs = now + ECHO_WINDOW_MS
                    }
                } else {
                    silenceExpectedMode = null
                }
            }
            persistLocked()
            val updated = buildStatusLocked(now)
            _status.value = updated
            lastSignature = signatureLocked(now)
            broadcastStatus = updated
        }
        broadcastStatus?.let(onStatusBroadcast)
    }

    private fun updateDndTimerLocked(durationSeconds: Int?, now: Long) {
        dndTimerCancel?.invoke()
        dndTimerCancel = null
        platform.cancelAlarm(QuietTarget.DND)
        if (durationSeconds == null) {
            dndDeadlineElapsedMs = null
            dndDeadlineWallMs = null
            return
        }
        val delayMs = durationSeconds * 1_000L
        val elapsedDeadline = now + delayMs
        dndDeadlineElapsedMs = elapsedDeadline
        dndDeadlineWallMs = wallClock() + delayMs
        scheduleDndTimerLocked(delayMs, elapsedDeadline)
    }

    private fun updateSilenceTimerLocked(durationSeconds: Int?, now: Long) {
        silenceTimerCancel?.invoke()
        silenceTimerCancel = null
        platform.cancelAlarm(QuietTarget.SILENCE)
        if (durationSeconds == null) {
            silenceDeadlineElapsedMs = null
            silenceDeadlineWallMs = null
            return
        }
        val delayMs = durationSeconds * 1_000L
        val elapsedDeadline = now + delayMs
        silenceDeadlineElapsedMs = elapsedDeadline
        silenceDeadlineWallMs = wallClock() + delayMs
        scheduleSilenceTimerLocked(delayMs, elapsedDeadline)
    }

    private fun scheduleDndTimerLocked(delayMs: Long, elapsedDeadline: Long) {
        dndTimerCancel?.invoke()
        dndTimerCancel = scheduler(delayMs) { onExpired(QuietTarget.DND) }
        platform.scheduleAlarm(QuietTarget.DND, elapsedDeadline)
    }

    private fun scheduleSilenceTimerLocked(delayMs: Long, elapsedDeadline: Long) {
        silenceTimerCancel?.invoke()
        silenceTimerCancel = scheduler(delayMs) { onExpired(QuietTarget.SILENCE) }
        platform.scheduleAlarm(QuietTarget.SILENCE, elapsedDeadline)
    }

    private fun clearDndOwnershipLocked() {
        dndOwned = false
        dndDeadlineElapsedMs = null
        dndDeadlineWallMs = null
        dndTimerCancel?.invoke()
        dndTimerCancel = null
        platform.cancelAlarm(QuietTarget.DND)
    }

    private fun clearSilenceOwnershipLocked() {
        silenceOwned = false
        silencePreviousMode = null
        silenceDeadlineElapsedMs = null
        silenceDeadlineWallMs = null
        silenceTimerCancel?.invoke()
        silenceTimerCancel = null
        platform.cancelAlarm(QuietTarget.SILENCE)
    }

    private fun effectiveDndLocked(now: Long): Boolean {
        val actual = platform.isDndActive()
        val expected = dndExpectedActive ?: return actual
        return if (actual == expected || now >= dndEchoUntilMs) actual else expected
    }

    private fun effectiveRingerModeLocked(now: Long): RingerMode {
        val actual = platform.ringerMode()
        val expected = silenceExpectedMode ?: return actual
        return if (actual == expected || now >= silenceEchoUntilMs) actual else expected
    }

    private fun buildStatusLocked(now: Long): PhoneQuietStatus {
        val dndAccess = platform.hasPolicyAccess()
        val dndActive = effectiveDndLocked(now)
        val dndRem = if (dndOwned) {
            dndDeadlineElapsedMs?.let { (it - now).coerceIn(0L, PhoneQuietLimits.MAX_REMAINING_MS) }
        } else {
            null
        }
        val ringerMode = effectiveRingerModeLocked(now)
        val silRem = if (silenceOwned) {
            silenceDeadlineElapsedMs?.let { (it - now).coerceIn(0L, PhoneQuietLimits.MAX_REMAINING_MS) }
        } else {
            null
        }
        return PhoneQuietStatus(
            dndAccess = dndAccess,
            dndActive = dndActive,
            dndOwned = dndOwned,
            dndRemainingMs = dndRem,
            ringerMode = ringerMode,
            silenceOwned = silenceOwned,
            silenceRemainingMs = silRem,
        )
    }

    private fun signatureLocked(now: Long): SnapshotSignature = SnapshotSignature(
        dndAccess = platform.hasPolicyAccess(),
        dndActive = effectiveDndLocked(now),
        dndOwned = dndOwned,
        dndDeadlineElapsedMs = if (dndOwned) dndDeadlineElapsedMs else null,
        ringerMode = effectiveRingerModeLocked(now),
        silenceOwned = silenceOwned,
        silenceDeadlineElapsedMs = if (silenceOwned) silenceDeadlineElapsedMs else null,
    )

    private fun persistLocked() {
        store.save(
            PersistedPhoneQuietState(
                dndOwned = dndOwned,
                dndDeadlineWallMs = dndDeadlineWallMs,
                silenceOwned = silenceOwned,
                silenceDeadlineWallMs = silenceDeadlineWallMs,
                silencePreviousMode = silencePreviousMode,
                silenceExpectedMode = silenceExpectedMode,
            ),
        )
    }

    companion object {
        const val ECHO_WINDOW_MS = 1_500L
    }
}
