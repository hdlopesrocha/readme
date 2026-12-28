package com.pdfreader.feature.spatial.math

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin spatial mathematics used by the AR and virtual readers. World space is
 * right-handed with +Y up, -Z forward at zero yaw and metres as units, matching ARCore's
 * camera convention. Yaw/Pitch/Roll are expressed in degrees; positive yaw is clockwise when
 * viewed from above (turning to the right), positive pitch looks upwards and positive roll
 * tilts clockwise around the viewing direction.
 */
data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    operator fun times(scalar: Float) = Vec3(x * scalar, y * scalar, z * scalar)
    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z
    fun cross(other: Vec3) = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun distanceTo(other: Vec3): Float = (this - other).length()
    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f && len.isFinite()) Vec3(x / len, y / len, z / len) else ZERO
    }
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
    }
}

data class Quat(val w: Float = 1f, val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    fun normalized(): Quat {
        val len = sqrt(w * w + x * x + y * y + z * z)
        return if (len > 1e-6f && len.isFinite()) Quat(w / len, x / len, y / len, z / len) else IDENTITY
    }

    operator fun times(other: Quat): Quat = Quat(
        w * other.w - x * other.x - y * other.y - z * other.z,
        w * other.x + x * other.w + y * other.z - z * other.y,
        w * other.y - x * other.z + y * other.w + z * other.x,
        w * other.z + x * other.y - y * other.x + z * other.w,
    ).normalized()

    fun conjugate(): Quat = Quat(w, -x, -y, -z)

    /** Rotates [v] by this unit quaternion: q * v * q^-1. */
    fun rotate(v: Vec3): Vec3 {
        val qv = Vec3(x, y, z)
        val t = qv.cross(v) * 2f
        return v + t * w + qv.cross(t)
    }

    /** Row-major 3x3 rotation matrix mapping local vectors to world vectors. */
    fun toRotationMatrix(): FloatArray {
        val n = normalized()
        val w = n.w; val x = n.x; val y = n.y; val z = n.z
        return floatArrayOf(
            1f - 2f * (y * y + z * z), 2f * (x * y - z * w), 2f * (x * z + y * w),
            2f * (x * y + z * w), 1f - 2f * (x * x + z * z), 2f * (y * z - x * w),
            2f * (x * z - y * w), 2f * (y * z + x * w), 1f - 2f * (x * x + y * y),
        )
    }

    companion object {
        val IDENTITY = Quat(1f, 0f, 0f, 0f)

        fun fromAxisAngle(axis: Vec3, degrees: Float): Quat {
            val a = axis.normalized()
            if (a.length() < 1e-6f) return IDENTITY
            val half = Math.toRadians(degrees.toDouble()) / 2.0
            val s = kotlin.math.sin(half).toFloat()
            return Quat(cos(half).toFloat(), a.x * s, a.y * s, a.z * s).normalized()
        }

        /** Builds a camera/device orientation from clockwise-positive yaw, pitch and roll. */
        fun fromYawPitchRoll(yawDeg: Float, pitchDeg: Float, rollDeg: Float): Quat {
            val qYaw = fromAxisAngle(Vec3.UP, -yawDeg)
            val qPitch = fromAxisAngle(Vec3.RIGHT, pitchDeg)
            val qRoll = fromAxisAngle(Vec3(0f, 0f, 1f), -rollDeg)
            return (qYaw * qPitch * qRoll).normalized()
        }

        /** Converts a row-major 3x3 rotation matrix (local -> world) to a quaternion. */
        fun fromRotationMatrix(m: FloatArray): Quat {
            if (m.size < 9) return IDENTITY
            val m00 = m[0]; val m01 = m[1]; val m02 = m[2]
            val m10 = m[3]; val m11 = m[4]; val m12 = m[5]
            val m20 = m[6]; val m21 = m[7]; val m22 = m[8]
            val trace = m00 + m11 + m22
            val q = if (trace > 0f) {
                val s = sqrt(trace + 1f) * 2f
                Quat(0.25f * s, (m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s)
            } else if (m00 > m11 && m00 > m22) {
                val s = sqrt(1f + m00 - m11 - m22) * 2f
                Quat((m21 - m12) / s, 0.25f * s, (m01 + m10) / s, (m02 + m20) / s)
            } else if (m11 > m22) {
                val s = sqrt(1f + m11 - m00 - m22) * 2f
                Quat((m02 - m20) / s, (m01 + m10) / s, 0.25f * s, (m12 + m21) / s)
            } else {
                val s = sqrt(1f + m22 - m00 - m11) * 2f
                Quat((m10 - m01) / s, (m02 + m20) / s, (m12 + m21) / s, 0.25f * s)
            }
            return q.normalized()
        }
    }
}

data class Pose(
    val position: Vec3 = Vec3.ZERO,
    val orientation: Quat = Quat.IDENTITY,
) {
    fun forward(): Vec3 = orientation.rotate(Vec3.FORWARD)
    fun up(): Vec3 = orientation.rotate(Vec3.UP)
    fun right(): Vec3 = orientation.rotate(Vec3.RIGHT)

    /** Clockwise-positive heading in degrees, 0 facing -Z, +90 facing +X. */
    fun yawDegrees(): Float {
        val f = forward()
        return Math.toDegrees(atan2(f.x, -f.z).toDouble()).toFloat()
    }

    companion object {
        fun fromYawPitchRoll(yawDeg: Float, pitchDeg: Float, rollDeg: Float, position: Vec3 = Vec3.ZERO): Pose =
            Pose(position, Quat.fromYawPitchRoll(yawDeg, pitchDeg, rollDeg))
    }
}

data class OrientationAngles(
    val yawDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
)

/** Orientation extraction matching the [Pose] conventions. */
object OrientationMath {

    /**
     * Extracts orientation from a row-major device->world rotation matrix (the format of
     * Android's rotation-vector sensor). The camera looks along the device's -Z axis.
     */
    fun fromRotationMatrix(m: FloatArray): OrientationAngles {
        if (m.size < 9) return OrientationAngles(0f, 0f, 0f)
        // Columns of the local->world matrix: device +X (right), +Y (up), +Z (out of screen).
        val fwdX = -m[2]; val fwdY = -m[5]; val fwdZ = -m[8]
        val rightY = m[3]
        val upY = m[4]
        val yaw = Math.toDegrees(atan2(fwdX, -fwdZ).toDouble()).toFloat()
        val pitch = Math.toDegrees(asin(fwdY.coerceIn(-1f, 1f).toDouble())).toFloat()
        val roll = Math.toDegrees(atan2(-rightY, upY).toDouble()).toFloat()
        return OrientationAngles(yaw, pitch, roll)
    }

    fun fromQuaternion(q: Quat): OrientationAngles = fromRotationMatrix(q.toRotationMatrix())

    /**
     * Converts Android's East-North-Up world rotation matrix (from
     * `SensorManager.getRotationMatrixFromVector` / `getRotationMatrix`) into the spatial
     * world convention of this app (+X east, +Y up, -Z north). Row-major 3x3 in and out.
     */
    fun convertAndroidWorldMatrix(m: FloatArray): FloatArray {
        if (m.size < 9) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        // Android rows (east, north, up) -> our rows (east, up, south = -north).
        return floatArrayOf(
            m[0], m[1], m[2],
            m[6], m[7], m[8],
            -m[3], -m[4], -m[5],
        )
    }

    /** Wraps an angle to (-180, 180]. */
    fun normalizeDeltaDegrees(delta: Float): Float {
        var d = delta % 360f
        if (d <= -180f) d += 360f
        if (d > 180f) d -= 360f
        return d
    }

    fun normalize360(degrees: Float): Float {
        var d = degrees % 360f
        if (d < 0f) d += 360f
        return d
    }

    /** Shortest signed delta to go from [from] to [to] in (-180, 180]. */
    fun shortestDeltaDegrees(from: Float, to: Float): Float = normalizeDeltaDegrees(to - from)
}

/**
 * Complementary orientation fusion: the rotation-vector orientation corrects long-term drift
 * of the integrated gyroscope yaw, while gyroscope samples provide short-term smoothness
 * between platform orientation updates. Large disagreements are treated as sensor
 * discontinuities and reset the state instead of accumulating an error.
 */
class PoseFusion(
    private val correctionGain: Float = 0.18f,
    private val discontinuityThresholdDeg: Float = 45f,
    private val biasGain: Float = 0.0005f,
) {
    var yawDegrees: Float = 0f
        private set
    var initialised: Boolean = false
        private set
    var discontinuityResets: Int = 0
        private set
    var gyroBiasDegPerSec: Float = 0f
        private set
    var lastErrorDeg: Float = 0f
        private set

    fun clear() {
        initialised = false
        lastErrorDeg = 0f
    }

    fun reset(yawDeg: Float) {
        yawDegrees = OrientationMath.normalize360(yawDeg)
        initialised = true
        lastErrorDeg = 0f
    }

    /** Platform absolute orientation sample. Returns the fused yaw. */
    fun updateOrientation(yawDeg: Float): Float {
        if (!initialised) {
            reset(yawDeg)
            return yawDegrees
        }
        val error = OrientationMath.shortestDeltaDegrees(yawDegrees, yawDeg)
        lastErrorDeg = error
        if (abs(error) > discontinuityThresholdDeg) {
            yawDegrees = OrientationMath.normalize360(yawDeg)
            discontinuityResets++
            return yawDegrees
        }
        yawDegrees = OrientationMath.normalize360(yawDegrees + error * correctionGain)
        gyroBiasDegPerSec = (gyroBiasDegPerSec + error * biasGain).coerceIn(-5f, 5f)
        return yawDegrees
    }

    /** Integrates a clockwise-positive gyroscope yaw rate in degrees per second. */
    fun integrateGyro(clockwiseYawRateDegPerSec: Float, dtSeconds: Float): Float {
        if (!initialised || dtSeconds <= 0f || !dtSeconds.isFinite()) return yawDegrees
        val rate = (clockwiseYawRateDegPerSec - gyroBiasDegPerSec).coerceIn(-1200f, 1200f)
        yawDegrees = OrientationMath.normalize360(yawDegrees + rate * dtSeconds.coerceAtMost(0.25f))
        return yawDegrees
    }
}

/** Column-major 4x4 matrix helpers for OpenGL ES 2.0. */
object Mat4 {
    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += a[k * 4 + row] * b[col * 4 + k]
                }
                out[col * 4 + row] = sum
            }
        }
        return out
    }

    /** Translation * Rotation * Scale (column-major). */
    fun model(position: Vec3, orientation: Quat, scaleX: Float, scaleY: Float, scaleZ: Float): FloatArray {
        val r = orientation.normalized().toRotationMatrix()
        return floatArrayOf(
            r[0] * scaleX, r[3] * scaleX, r[6] * scaleX, 0f,
            r[1] * scaleY, r[4] * scaleY, r[7] * scaleY, 0f,
            r[2] * scaleZ, r[5] * scaleZ, r[8] * scaleZ, 0f,
            position.x, position.y, position.z, 1f,
        )
    }

    /** Inverse rigid camera transform (world -> camera). */
    fun view(cameraPose: Pose): FloatArray {
        val c = cameraPose.orientation.normalized().conjugate()
        val r = c.toRotationMatrix()
        val p = cameraPose.position
        // -R^T * p; with c = R^T columns are c's rows? toRotationMatrix of conjugate is R^T.
        val tx = -(r[0] * p.x + r[1] * p.y + r[2] * p.z)
        val ty = -(r[3] * p.x + r[4] * p.y + r[5] * p.z)
        val tz = -(r[6] * p.x + r[7] * p.y + r[8] * p.z)
        return floatArrayOf(
            r[0], r[3], r[6], 0f,
            r[1], r[4], r[7], 0f,
            r[2], r[5], r[8], 0f,
            tx, ty, tz, 1f,
        )
    }

    fun perspective(fovYDegrees: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(Math.toRadians(fovYDegrees.toDouble()) / 2.0).toFloat()
        val safeAspect = if (aspect > 0f && aspect.isFinite()) aspect else 1f
        val nf = 1f / (near - far)
        return floatArrayOf(
            f / safeAspect, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, (far + near) * nf, -1f,
            0f, 0f, 2f * far * near * nf, 0f,
        )
    }
}
