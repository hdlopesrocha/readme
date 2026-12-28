package com.pdfreader.feature.spatial.navigation

import com.pdfreader.feature.spatial.math.OrientationMath
import kotlin.math.abs
import kotlin.math.exp

/** Configuration of the optional 360° rotational navigation system. */
data class RotationalConfig(
    val degreesPerPage: Float = 30f,
    val sensitivity: Float = 1f,
    val debounceMs: Long = 120L,
    val transitionMs: Int = 250,
    val maxGapMs: Long = 400L,
    val maxSampleJumpDeg: Float = 45f,
    val maxAngularSpeedDegPerSec: Float = 900f,
    val driftRateThresholdDegPerSec: Float = 0.8f,
    val driftWindowMs: Long = 1500L,
    val driftDecayTauSeconds: Float = 0.35f,
) {
    fun sanitized(): RotationalConfig = copy(
        degreesPerPage = degreesPerPage.coerceIn(10f, 180f),
        sensitivity = sensitivity.coerceIn(0.25f, 2f),
        debounceMs = debounceMs.coerceIn(0L, 1000L),
        transitionMs = transitionMs.coerceIn(0, 1000),
        maxGapMs = maxGapMs.coerceIn(120L, 5000L),
        maxSampleJumpDeg = maxSampleJumpDeg.coerceIn(20f, 170f),
        maxAngularSpeedDegPerSec = maxAngularSpeedDegPerSec.coerceIn(180f, 3000f),
        driftRateThresholdDegPerSec = driftRateThresholdDegPerSec.coerceIn(0.05f, 5f),
        driftWindowMs = driftWindowMs.coerceIn(250L, 10_000L),
        driftDecayTauSeconds = driftDecayTauSeconds.coerceIn(0.05f, 5f),
    )
}

enum class DiscontinuityReason { NONE, TIME_GAP, SAMPLE_JUMP, ANGULAR_SPEED, TRACKING_INTERRUPTED }

data class RotationalUpdate(
    val pageChanged: Boolean = false,
    val deltaSteps: Int = 0,
    val currentPage: Int = 0,
    val residualYawDeg: Float = 0f,
    val relativeYawDeg: Float = 0f,
    val discontinuity: Boolean = false,
    val discontinuityReason: DiscontinuityReason? = null,
    val calibrated: Boolean = false,
)

/**
 * Deterministic relative-yaw circular page navigator for "ROTATIONAL NAVIGATION — 360°".
 *
 * Clockwise rotation (positive yaw delta, turning right) advances to the next page and
 * counterclockwise rotation goes backwards; each [RotationalConfig.degreesPerPage] interval
 * commits one page transition and page indices wrap modulo the page count. The navigator is
 * independent of absolute north because only deltas relative to an explicit calibration are
 * accumulated.
 *
 * Discontinuity handling:
 *  - sample gaps longer than [RotationalConfig.maxGapMs], single-sample jumps larger than
 *    [RotationalConfig.maxSampleJumpDeg] or angular speeds above
 *    [RotationalConfig.maxAngularSpeedDegPerSec] are rejected and re-anchor the sensor
 *    baseline without emitting a page change;
 *  - at most one page transition is committed per accepted sample, transitions are debounced
 *    by [RotationalConfig.debounceMs], and leftover rotation beyond one interval is clamped so
 *    a large movement cannot bank several page skips;
 *  - [pause]/[onTrackingLost] drop the sample baseline; [resume]/[onTrackingRegained] re-anchor
 *    to the supplied yaw without changing the current page;
 *  - slow stationary drift is bled out of the residual angle.
 */
class RotationalNavigator(
    initialPage: Int = 0,
    pageCount: Int = 0,
    config: RotationalConfig = RotationalConfig(),
) {
    var config: RotationalConfig = config.sanitized()
        private set

    var currentPage: Int = initialPage
        private set

    var pageCount: Int = pageCount.coerceAtLeast(0)
        private set

    var calibrated: Boolean = false
        private set

    var enabled: Boolean = true
        private set

    var paused: Boolean = false
        private set

    var trackingLost: Boolean = false
        private set

    var relativeYawDeg: Float = 0f
        private set

    var residualYawDeg: Float = 0f
        private set

    var discontinuityCount: Int = 0
        private set

    var lastTransitionTimestampNanos: Long = Long.MIN_VALUE
        private set

    private var lastYawDeg: Float? = null
    private var lastTimestampNanos: Long = -1L
    private var stationaryMs: Long = 0L

    private fun currentState(
        deltaSteps: Int = 0,
        pageChanged: Boolean = false,
        discontinuity: Boolean = false,
        reason: DiscontinuityReason? = null,
    ) = RotationalUpdate(
        pageChanged = pageChanged,
        deltaSteps = deltaSteps,
        currentPage = currentPage,
        residualYawDeg = residualYawDeg,
        relativeYawDeg = relativeYawDeg,
        discontinuity = discontinuity,
        discontinuityReason = reason,
        calibrated = calibrated,
    )

    fun updateConfig(newConfig: RotationalConfig) {
        config = newConfig.sanitized()
        if (pageCount > 0) currentPage = currentPage.coerceIn(0, pageCount - 1)
    }

    fun setPageCount(count: Int) {
        pageCount = count.coerceAtLeast(0)
        currentPage = if (pageCount == 0) 0 else currentPage.coerceIn(0, pageCount - 1)
        residualYawDeg = 0f
    }

    /** External page selection (buttons, menu, thumbnails). Motion position is untouched. */
    fun setCurrentPage(page: Int) {
        if (pageCount <= 0) {
            currentPage = 0
            return
        }
        currentPage = ((page % pageCount) + pageCount) % pageCount
        residualYawDeg = 0f
        relativeYawDeg = 0f
        stationaryMs = 0L
        lastTransitionTimestampNanos = Long.MIN_VALUE
        // Keep lastYaw/lastTimestamp so the next delta starts from the current physical heading.
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) {
            calibrated = false
            lastYawDeg = null
            residualYawDeg = 0f
            relativeYawDeg = 0f
        }
    }

    /** Sets the heading baseline. Does not change the current page. */
    fun calibrate(yawDeg: Float, timestampNanos: Long) {
        calibrated = true
        lastYawDeg = yawDeg
        lastTimestampNanos = timestampNanos
        residualYawDeg = 0f
        relativeYawDeg = 0f
        stationaryMs = 0L
        lastTransitionTimestampNanos = Long.MIN_VALUE
    }

    fun pause() {
        paused = true
        lastYawDeg = null
        stationaryMs = 0L
    }

    fun resume(yawDeg: Float, timestampNanos: Long) {
        paused = false
        lastYawDeg = yawDeg
        lastTimestampNanos = timestampNanos
        stationaryMs = 0L
    }

    fun onTrackingLost() {
        trackingLost = true
        lastYawDeg = null
        stationaryMs = 0L
    }

    fun onTrackingRegained(yawDeg: Float, timestampNanos: Long) {
        trackingLost = false
        lastYawDeg = yawDeg
        lastTimestampNanos = timestampNanos
        stationaryMs = 0L
    }

    /**
     * Consumes one yaw sample (clockwise-positive degrees, absolute or calibrated—only
     * deltas matter) and returns the resulting page transition, if any.
     */
    fun onYawSample(yawDeg: Float, timestampNanos: Long): RotationalUpdate {
        if (!enabled || !yawDeg.isFinite() || pageCount <= 0) return currentState()
        if (paused || trackingLost) {
            lastYawDeg = null
            lastTimestampNanos = timestampNanos
            return currentState()
        }
        if (!calibrated || lastYawDeg == null || lastTimestampNanos < 0L) {
            calibrate(yawDeg, timestampNanos)
            return currentState()
        }
        val dtNanos = timestampNanos - lastTimestampNanos
        if (dtNanos <= 0L) return currentState()
        val dtMs = dtNanos / 1_000_000L
        val previousYaw = lastYawDeg ?: yawDeg
        val rawDelta = OrientationMath.shortestDeltaDegrees(previousYaw, yawDeg)

        if (dtMs > config.maxGapMs) {
            lastYawDeg = yawDeg
            lastTimestampNanos = timestampNanos
            discontinuityCount++
            return currentState(discontinuity = true, reason = DiscontinuityReason.TIME_GAP)
        }
        val dtSec = dtNanos / 1_000_000_000f
        val angularSpeed = if (dtSec > 0f) abs(rawDelta) / dtSec else Float.MAX_VALUE

        lastYawDeg = yawDeg
        lastTimestampNanos = timestampNanos

        if (abs(rawDelta) > config.maxSampleJumpDeg) {
            discontinuityCount++
            stationaryMs = 0L
            return currentState(discontinuity = true, reason = DiscontinuityReason.SAMPLE_JUMP)
        }
        if (angularSpeed > config.maxAngularSpeedDegPerSec) {
            discontinuityCount++
            stationaryMs = 0L
            return currentState(discontinuity = true, reason = DiscontinuityReason.ANGULAR_SPEED)
        }

        if (angularSpeed < config.driftRateThresholdDegPerSec) {
            stationaryMs += dtMs
        } else {
            stationaryMs = 0L
        }

        val adjusted = rawDelta * config.sensitivity
        residualYawDeg += adjusted
        relativeYawDeg += adjusted

        // Slow stationary drift (gyro bias / compass wander) is bled toward zero.
        if (stationaryMs >= config.driftWindowMs && dtSec > 0f) {
            val factor = exp(-dtSec / config.driftDecayTauSeconds)
            val decayed = residualYawDeg * factor
            relativeYawDeg += decayed - residualYawDeg
            residualYawDeg = decayed
        }

        val threshold = config.degreesPerPage
        val debounceOk = lastTransitionTimestampNanos == Long.MIN_VALUE ||
            (timestampNanos - lastTransitionTimestampNanos) >= config.debounceMs * 1_000_000L
        // A 0.001° tolerance avoids stalling exactly on the boundary because of float rounding.
        val thresholdEdge = threshold - 0.05f
        val step = when {
            debounceOk && residualYawDeg >= thresholdEdge -> 1
            debounceOk && residualYawDeg <= -thresholdEdge -> -1
            else -> 0
        }
        if (step == 0) return currentState()

        currentPage = ((currentPage + step) % pageCount + pageCount) % pageCount
        // Carry the fractional remainder for accurate interval accounting, but clamp it so a
        // single large sample cannot bank multiple page transitions.
        residualYawDeg -= step * threshold
        val maxCarry = threshold * 0.5f
        residualYawDeg = residualYawDeg.coerceIn(-maxCarry, maxCarry)
        lastTransitionTimestampNanos = timestampNanos
        return currentState(deltaSteps = step, pageChanged = true)
    }
}
