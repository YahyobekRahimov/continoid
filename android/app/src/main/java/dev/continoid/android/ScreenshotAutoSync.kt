package dev.continoid.android

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore

/**
 * Send screenshots automatically: while the switch is on and this phone can see all photos, each new
 * screenshot in the screenshots folder goes to the selected Mac through the normal file transfer queue. The switch is this phone's own and is never synced.
 */
internal class ScreenshotAutoSyncWatcher(
    private val context: Context,
    private val enabled: () -> Boolean,
    private val onScreenshot: (ScreenshotRow) -> Unit,
    private val source: ScreenshotSource = MediaStoreScreenshotSource(context.contentResolver),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val resolver = context.contentResolver
    private val handler = Handler(Looper.getMainLooper())
    private var observing = false
    private var active = false
    private var baselineMillis = 0L
    private val seen = mutableMapOf<Long, Long>()

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            handler.post { check() }
        }
    }

    fun start() {
        if (observing) return
        observing = true
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        if (enabled()) reset() else active = false
    }

    fun stop() {
        if (!observing) return
        observing = false
        active = false
        resolver.unregisterContentObserver(observer)
        seen.clear()
    }

    /** Called when the switch changes: start watching, or stop and forget what was on screen. */
    fun refresh() {
        if (enabled() && !active) reset() else if (!enabled()) {
            active = false
            seen.clear()
        }
    }

    private fun reset() {
        active = enabled()
        baselineMillis = now()
        seen.clear()
        runCatching { source.recentImages(baselineMillis - CLOCK_SKEW_MILLIS) }
            .getOrDefault(emptyList())
            .forEach { seen[it.id] = it.timeMillis }
    }

    private fun check() {
        if (!observing || !enabled()) {
            active = false
            return
        }
        if (PhotoPermissions.access(context) != PhotoAccess.FULL) return
        if (!active) {
            reset()
            return
        }
        val since = maxOf(baselineMillis, now() - RECENT_WINDOW_MILLIS)
        val rows = runCatching { source.recentImages(since - CLOCK_SKEW_MILLIS) }.getOrElse { return }
        seen.values.removeAll { it < since }
        for (row in newScreenshots(rows, seen.keys, since)) {
            seen[row.id] = row.timeMillis
            onScreenshot(row)
        }
    }

    private companion object {
        /** MediaStore's DATE_ADDED has one-second resolution; the phone clock can disagree a little. */
        const val CLOCK_SKEW_MILLIS = 5_000L
        const val RECENT_WINDOW_MILLIS = 120_000L
    }
}

/** Screenshots added since [sinceMillis] that were not seen yet, oldest first. Pure, for the unit test. */
internal fun newScreenshots(
    rows: List<ScreenshotRow>,
    seen: Set<Long>,
    sinceMillis: Long,
): List<ScreenshotRow> = rows
    .filter { it.inScreenshotsFolder && it.ready && it.id !in seen && it.timeMillis >= sinceMillis }
    .sortedWith(compareBy({ it.timeMillis }, { it.id }))
