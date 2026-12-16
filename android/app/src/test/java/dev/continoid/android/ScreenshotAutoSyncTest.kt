package dev.continoid.android

import org.junit.Assert.assertEquals
import org.junit.Test

/** Send screenshots automatically: which new rows go, in order, once each (ScreenshotAutoSync.kt). */
class ScreenshotAutoSyncTest {
    private val now = 1_790_000_000_000L

    private fun shot(
        id: Long,
        ageMillis: Long,
        relativePath: String? = "DCIM/Screenshots/",
        bucket: String? = "Screenshots",
        size: Long = 420_000,
        pending: Boolean = false,
    ) = ScreenshotRow(
        id = id,
        relativePath = relativePath,
        bucket = bucket,
        dataPath = null,
        dateAddedSeconds = (now - ageMillis) / 1000,
        dateTakenMillis = 0,
        size = size,
        pending = pending,
        mime = "image/png",
        name = "Screenshot_$id.png",
    )

    @Test
    fun onlyNewReadyScreenshotsFromTheFolder() {
        val rows = listOf(
            shot(1, 3_000),
            shot(2, 2_000, pending = true),
            shot(3, 1_000, relativePath = "DCIM/Camera/", bucket = "Camera"),
            shot(4, 500),
            shot(5, 0, size = 0),
        )
        assertEquals(listOf(1L, 4L), newScreenshots(rows, emptySet(), now - 10_000).map { it.id })
    }

    @Test
    fun alreadySeenAndOlderRowsAreLeftAlone() {
        val rows = listOf(shot(1, 30_000), shot(2, 1_000), shot(3, 500))
        assertEquals(
            listOf(3L),
            newScreenshots(rows, setOf(1L, 2L), now - 100_000).map { it.id },
        )
        assertEquals(emptyList<Long>(), newScreenshots(rows, setOf(1L, 2L, 3L), now - 100_000).map { it.id })
    }

    @Test
    fun rowsTakenBeforeTheSwitchAreNotSent() {
        val rows = listOf(shot(1, 8_000), shot(2, 1_000))
        assertEquals(listOf(2L), newScreenshots(rows, emptySet(), now - 5_000).map { it.id })
    }
}
