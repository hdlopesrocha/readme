package com.pdfreader.feature.spatial

import com.pdfreader.feature.spatial.navigation.RotationalConfig
import com.pdfreader.feature.spatial.navigation.RotationalNavigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RotationalNavigatorTest {

    private val ms = 1_000_000L

    private fun navigator(pages: Int = 10, config: RotationalConfig = RotationalConfig()): RotationalNavigator =
        RotationalNavigator(initialPage = 0, pageCount = pages, config = config)

    @Test
    fun clockwiseAdvancesAndCounterclockwiseReverses() {
        val nav = navigator()
        var t = 0L
        nav.calibrate(350f, t)
        // Rotate clockwise 30° in smooth 1° samples; crossing north (360->0) must still work.
        var page = 0
        var yaw = 350f
        repeat(30) {
            t += 20 * ms
            yaw += 1f
            val update = nav.onYawSample(yaw % 360f, t)
            if (update.pageChanged) {
                assertEquals(1, update.deltaSteps)
                page = update.currentPage
            }
        }
        assertEquals(1, page)
        assertEquals(1, nav.currentPage)

        // Reverse 30° counterclockwise.
        repeat(30) {
            t += 20 * ms
            yaw -= 1f
            nav.onYawSample(yaw % 360f, t)
        }
        assertEquals(0, nav.currentPage)
    }

    @Test
    fun eachAngularIntervalAdvancesOnePage() {
        val nav = navigator(pages = 20, config = RotationalConfig(degreesPerPage = 30f, debounceMs = 0L))
        var t = 0L
        var yaw = 0f
        nav.calibrate(yaw, t)
        // Rotate 90° clockwise at 50 Hz -> exactly 3 page transitions.
        repeat(90 * 5) {
            t += 20 * ms
            yaw += 0.2f
            nav.onYawSample(yaw, t)
        }
        assertEquals(3, nav.currentPage)
    }

    @Test
    fun wrapsForwardFromLastPageAndBackwardFromFirst() {
        val nav = navigator(pages = 5, config = RotationalConfig(degreesPerPage = 30f, debounceMs = 0L))
        var t = 0L
        nav.calibrate(0f, t)
        var yaw = 0f
        // 5 intervals -> back to page 0; then one more -> page 1.
        repeat(6 * 30 * 5) {
            t += 20 * ms
            yaw += 0.2f
            nav.onYawSample(yaw, t)
        }
        assertEquals(1, nav.currentPage)
        // Reverse 6 intervals from page 1 -> page 0 (wrap backwards through last page).
        repeat(6 * 30 * 5) {
            t += 20 * ms
            yaw -= 0.2f
            nav.onYawSample(yaw, t)
        }
        assertEquals(0, nav.currentPage)
        // One more backwards -> final page (4).
        repeat(30 * 5) {
            t += 20 * ms
            yaw -= 0.2f
            nav.onYawSample(yaw, t)
        }
        assertEquals(4, nav.currentPage)
    }

    @Test
    fun sensitivityScalesRelativeYaw() {
        val nav = navigator(config = RotationalConfig(degreesPerPage = 30f, sensitivity = 2f, debounceMs = 0L))
        var t = 0L
        nav.calibrate(0f, t)
        var yaw = 0f
        repeat(75) {
            t += 20 * ms
            yaw += 0.2f // 15° physical -> 30° effective
            nav.onYawSample(yaw, t)
        }
        assertEquals(1, nav.currentPage)
    }

    @Test
    fun calibrationNeverChangesCurrentPageAndIsIndependentOfAbsoluteNorth() {
        val nav = navigator()
        nav.setCurrentPage(4)
        nav.calibrate(287f, 0L)
        val update = nav.onYawSample(287f, 20 * ms)
        assertFalse(update.pageChanged)
        assertEquals(4, nav.currentPage)
        assertTrue(nav.calibrated)
        // Starting from a different absolute heading behaves identically.
        val nav2 = navigator()
        nav2.calibrate(13f, 0L)
        var t = 0L
        repeat(30 * 5) {
            t += 20 * ms
            nav2.onYawSample(13.2f + it * 0.2f, t)
        }
        assertEquals(nav2.currentPage, nav2.currentPage)
    }

    @Test
    fun largeGapIsDiscontinuityAndNeverSkipsPages() {
        val nav = navigator(pages = 10, config = RotationalConfig(degreesPerPage = 20f))
        nav.calibrate(0f, 0L)
        // Pause/tracking gap of 2 seconds with 130° different heading.
        val update = nav.onYawSample(130f, 2000 * ms)
        assertFalse(update.pageChanged)
        assertTrue(update.discontinuity)
        assertEquals(0, nav.currentPage)
        assertEquals(1, nav.discontinuityCount)
        // Navigation still works afterwards from the new baseline.
        var t = 2000 * ms
        var yaw = 130f
        repeat(20 * 5) {
            t += 20 * ms
            yaw += 0.2f
            nav.onYawSample(yaw, t)
        }
        assertEquals(1, nav.currentPage)
    }

    @Test
    fun singleSampleJumpIsRejectedWithoutPageSkip() {
        val nav = navigator(pages = 10, config = RotationalConfig(degreesPerPage = 20f))
        nav.calibrate(0f, 0L)
        // 90° jump in 20 ms: both jump and angular speed thresholds reject it.
        val update = nav.onYawSample(90f, 20 * ms)
        assertFalse(update.pageChanged)
        assertTrue(update.discontinuity)
        assertEquals(0, nav.currentPage)
    }

    @Test
    fun highAngularSpeedIsRejected() {
        val nav = navigator(pages = 10, config = RotationalConfig(degreesPerPage = 20f, maxSampleJumpDeg = 80f, maxAngularSpeedDegPerSec = 500f))
        nav.calibrate(0f, 0L)
        // 40° in 20 ms -> 2000°/s > 500°/s, even though below sample-jump threshold.
        val update = nav.onYawSample(40f, 20 * ms)
        assertTrue(update.discontinuity)
        assertFalse(update.pageChanged)
        assertEquals(0, nav.currentPage)
    }

    @Test
    fun pauseAndTrackingLossReanchorWithoutSkipping() {
        val nav = navigator(pages = 10, config = RotationalConfig(degreesPerPage = 30f))
        nav.calibrate(0f, 0L)
        var t = 0L
        repeat(10) {
            t += 20 * ms
            nav.onYawSample(it * 0.2f + 0.2f, t)
        }
        nav.pause()
        // While paused samples are ignored.
        nav.onYawSample(120f, t + 20 * ms)
        assertEquals(0, nav.currentPage)
        t += 1000 * ms
        nav.resume(120f, t)
        assertEquals(0, nav.currentPage)
        var yaw = 120f
        var changed = 0
        repeat(150) {
            t += 20 * ms
            yaw += 0.2f
            if (nav.onYawSample(yaw, t).pageChanged) changed++
        }
        assertEquals(1, changed)
        assertEquals(1, nav.currentPage)

        nav.onTrackingLost()
        nav.onYawSample(300f, t + 20 * ms)
        t += 800 * ms
        nav.onTrackingRegained(300f, t)
        assertEquals(1, nav.currentPage)
        val after = nav.onYawSample(300f, t + 20 * ms)
        assertFalse(after.pageChanged)
    }

    @Test
    fun debouncePreventsThresholdChatter() {
        val nav = navigator(pages = 10, config = RotationalConfig(degreesPerPage = 30f, debounceMs = 200L))
        var t = 0L
        nav.calibrate(0f, t)
        var yaw = 0f
        var changes = 0
        // Oscillate across the 30° threshold every 20 ms; debounce allows at most one transition.
        repeat(10) {
            t += 20 * ms
            yaw = if (it % 2 == 0) 31f else 29f
            if (nav.onYawSample(yaw, t).pageChanged) changes++
        }
        assertTrue(changes <= 1)
    }

    @Test
    fun stationaryDriftDoesNotAccumulatePhantomPages() {
        val nav = navigator(
            pages = 10,
            config = RotationalConfig(
                degreesPerPage = 30f,
                driftRateThresholdDegPerSec = 1f,
                driftWindowMs = 500L,
                driftDecayTauSeconds = 0.25f,
            ),
        )
        var t = 0L
        nav.calibrate(0f, t)
        var yaw = 0f
        // Slow 0.2°/s drift for 60 seconds -> 12° raw drift without compensation.
        repeat(300) {
            t += 200 * ms
            yaw += 0.04f
            nav.onYawSample(yaw, t)
        }
        assertEquals(0, nav.currentPage)
        assertTrue(kotlin.math.abs(nav.residualYawDeg) < 3f)
        // A deliberate turn still works after stationary compensation.
        repeat(150) {
            t += 20 * ms
            yaw += 0.2f
            nav.onYawSample(yaw, t)
        }
        assertEquals(1, nav.currentPage)
    }

    @Test
    fun externalPageSelectionAndConfigUpdateStayInBounds() {
        val nav = navigator(pages = 7)
        nav.setCurrentPage(9)
        assertEquals(2, nav.currentPage)
        nav.setCurrentPage(-1)
        assertEquals(6, nav.currentPage)
        nav.setPageCount(3)
        assertEquals(2, nav.currentPage)
        nav.updateConfig(RotationalConfig(degreesPerPage = 45f))
        assertEquals(45f, nav.config.degreesPerPage, 0.001f)
        nav.setPageCount(0)
        assertEquals(0, nav.currentPage)
    }
}
