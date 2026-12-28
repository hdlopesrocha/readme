package com.pdfreader.feature.spatial.tracking

import com.pdfreader.feature.spatial.math.Pose
import com.pdfreader.feature.spatial.math.Quat
import com.pdfreader.feature.spatial.math.Vec3

/** Explicit capability reported by a tracking source; simulated movement is never 6-DoF. */
enum class TrackingCapability(val label: String) {
    NONE("No tracking"),
    ORIENTATION_3DOF("3-DoF orientation tracking"),
    AR_WORLD_6DOF("ARCore 6-DoF world tracking"),
    HEADSET_6DOF("Headset 6-DoF tracking"),
    SOFTWARE_LOCOMOTION("Software locomotion (simulated movement)"),
}

data class TrackingStatus(
    val capability: TrackingCapability = TrackingCapability.NONE,
    val active: Boolean = false,
    val message: String? = null,
)

data class YawSample(val yawDegrees: Float, val timestampNanos: Long)

/**
 * Thread-safe snapshot shared between the tracking sources (sensor thread / GL thread), the
 * ViewModel and the GL renderer. Sensor and GL threads write the live pose fields; the
 * renderer reads them every frame without recomposing Compose.
 */
class SpatialTrackingState {
    @Volatile var orientation: Quat = Quat.fromYawPitchRoll(0f, 0f, 0f)
    @Volatile var yawDegrees: Float = 0f
    @Volatile var pitchDegrees: Float = 0f
    @Volatile var rollDegrees: Float = 0f
    @Volatile var orientationTimestampNanos: Long = 0L

    /** Virtual-mode software locomotion offset (never presented as physical tracking). */
    @Volatile var locomotionPosition: Vec3 = Vec3.ZERO

    /** Latest ARCore camera pose in ARCore world coordinates; null in virtual mode. */
    @Volatile var arPose: Pose? = null
    @Volatile var arTracking: Boolean = false
    @Volatile var arStatusMessage: String? = null

    @Volatile var capability: TrackingCapability = TrackingCapability.NONE
    @Volatile var capabilityActive: Boolean = false

    @Volatile var tanHalfFovX: Float = 0.57735026f
    @Volatile var tanHalfFovY: Float = 0.57735026f
    @Volatile var viewportWidth: Int = 1
    @Volatile var viewportHeight: Int = 1

    fun cameraPose(): Pose = arPose ?: Pose(locomotionPosition, orientation)

    fun liveYawDegrees(): Float = if (arPose != null) arPose!!.yawDegrees() else yawDegrees

    fun resetVirtualOrientation() {
        orientation = Quat.fromYawPitchRoll(0f, 0f, 0f)
        yawDegrees = 0f
        pitchDegrees = 0f
        rollDegrees = 0f
        orientationTimestampNanos = 0L
    }

    fun resetLocomotion() {
        locomotionPosition = Vec3.ZERO
    }
}
