package com.pdfreader.feature.spatial.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.pdfreader.feature.spatial.math.OrientationMath
import com.pdfreader.feature.spatial.math.PoseFusion
import com.pdfreader.feature.spatial.math.Quat
import com.pdfreader.feature.spatial.math.Vec3

/**
 * Camera-less orientation tracking using Android's sensor fusion.
 *
 * Uses `TYPE_ROTATION_VECTOR` (falling back to `TYPE_GAME_ROTATION_VECTOR`, then
 * accelerometer + magnetometer) for absolute-orientation correction and `TYPE_GYROSCOPE`
 * for short-term smoothness through [PoseFusion]. This source is explicitly 3-DoF: its
 * position stays at zero, and the ViewModel labels any virtual position change as software
 * locomotion rather than physical movement. No camera or ARCore session is used here.
 */
class OrientationTracker(
    context: Context,
    private val state: SpatialTrackingState,
    private val onYawSample: (YawSample) -> Unit,
    private val onStatus: (TrackingStatus) -> Unit,
) : SensorEventListener {

    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? = sensorManager?.let { sm ->
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    }
    private val gyroSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val fusion = PoseFusion()
    private val rotationMatrix = FloatArray(9)
    private val accelGravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)

    private var hasAccel = false
    private var hasMag = false
    private var lastGyroNanos = 0L
    private var lastEmitNanos = 0L
    private var running = false

    val hasOrientationHardware: Boolean get() = rotationSensor != null || (accelerometer != null && magnetometer != null)

    fun start() {
        val sm = sensorManager
        if (sm == null || running) return
        if (!hasOrientationHardware) {
            state.capability = TrackingCapability.NONE
            state.capabilityActive = false
            onStatus(TrackingStatus(TrackingCapability.NONE, active = false, message = "No orientation sensor is available on this device."))
            return
        }
        running = true
        state.arPose = null
        state.capability = TrackingCapability.ORIENTATION_3DOF
        state.capabilityActive = false
        lastGyroNanos = 0L
        lastEmitNanos = 0L
        fusion.clear()
        rotationSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        if (rotationSensor == null) {
            accelerometer?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
            magnetometer?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        gyroSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        onStatus(
            TrackingStatus(
                TrackingCapability.ORIENTATION_3DOF,
                active = false,
                message = "3-DoF orientation tracking only — position is not tracked (no camera-less 6-DoF hardware).",
            ),
        )
    }

    fun stop() {
        running = false
        sensorManager?.unregisterListener(this)
        state.capabilityActive = false
        onStatus(TrackingStatus(TrackingCapability.NONE, active = false, message = "Orientation tracking stopped."))
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                applyOrientationMatrix(rotationMatrix, event.timestamp)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelGravity, 0, 3)
                hasAccel = true
                if (rotationSensor == null && hasMag) computeFromAccelMag(event.timestamp)
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, geomagnetic, 0, 3)
                hasMag = true
                if (rotationSensor == null && hasAccel) computeFromAccelMag(event.timestamp)
            }
            Sensor.TYPE_GYROSCOPE -> integrateGyro(event)
        }
    }

    private fun computeFromAccelMag(timestampNanos: Long) {
        if (SensorManager.getRotationMatrix(rotationMatrix, null, accelGravity, geomagnetic)) {
            applyOrientationMatrix(rotationMatrix, timestampNanos)
        }
    }

    private fun applyOrientationMatrix(androidEnuMatrix: FloatArray, timestampNanos: Long) {
        val ourMatrix = OrientationMath.convertAndroidWorldMatrix(androidEnuMatrix)
        val rawQuat = Quat.fromRotationMatrix(ourMatrix)
        val angles = OrientationMath.fromQuaternion(rawQuat)
        val fusedYaw = if (!fusion.initialised) {
            fusion.reset(angles.yawDeg)
            angles.yawDeg
        } else {
            fusion.updateOrientation(angles.yawDeg)
        }
        val orientation = Quat.fromYawPitchRoll(fusedYaw, angles.pitchDeg, angles.rollDeg)
        state.orientation = orientation
        state.yawDegrees = fusedYaw
        state.pitchDegrees = angles.pitchDeg
        state.rollDegrees = angles.rollDeg
        val now = SystemClock.elapsedRealtimeNanos()
        state.orientationTimestampNanos = now
        state.capability = TrackingCapability.ORIENTATION_3DOF
        state.capabilityActive = true
        if (lastEmitNanos == 0L || now - lastEmitNanos >= SAMPLE_INTERVAL_NANOS) {
            lastEmitNanos = now
            onYawSample(YawSample(fusedYaw, now))
        }
    }

    private fun integrateGyro(event: SensorEvent) {
        val now = event.timestamp
        val last = lastGyroNanos
        lastGyroNanos = now
        if (last == 0L) return
        val dt = (now - last) / 1_000_000_000f
        if (dt <= 0f || dt > 0.25f) return
        if (!fusion.initialised) return
        // event.values are device angular rates in rad/s (X right, Y up, Z out of screen).
        val worldRate = state.orientation.rotate(Vec3(event.values[0], event.values[1], event.values[2]))
        // Positive yaw is clockwise; rotation about world +Y (counterclockwise) decreases yaw.
        val clockwiseYawRateDegPerSec = -Math.toDegrees(worldRate.y.toDouble()).toFloat()
        val fusedYaw = fusion.integrateGyro(clockwiseYawRateDegPerSec, dt)
        state.orientation = Quat.fromYawPitchRoll(fusedYaw, state.pitchDegrees, state.rollDegrees)
        state.yawDegrees = fusedYaw
        val elapsed = SystemClock.elapsedRealtimeNanos()
        state.orientationTimestampNanos = elapsed
        if (lastEmitNanos == 0L || elapsed - lastEmitNanos >= SAMPLE_INTERVAL_NANOS) {
            lastEmitNanos = elapsed
            onYawSample(YawSample(fusedYaw, elapsed))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val SAMPLE_INTERVAL_NANOS = 20_000_000L // 50 Hz cap
    }
}
