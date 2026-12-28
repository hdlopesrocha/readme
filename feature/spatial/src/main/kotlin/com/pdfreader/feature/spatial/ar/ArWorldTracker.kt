package com.pdfreader.feature.spatial.ar

import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.pdfreader.feature.spatial.math.Pose
import com.pdfreader.feature.spatial.math.Quat
import com.pdfreader.feature.spatial.math.Vec3

/** Outline of a detected ARCore plane for subtle placement feedback. */
data class ArPlaneOutline(
    val points: List<Vec3>,
    val vertical: Boolean,
)

data class ArPlaneHit(
    val valid: Boolean,
    val position: Vec3 = Vec3.ZERO,
    val normal: Vec3 = Vec3.ZERO,
    val distanceMeters: Float = 0f,
    val tracking: Boolean = false,
    val verticalSurface: Boolean = false,
    val reason: String? = null,
)

object ArWorldTracker {
    fun toPose(arPose: com.google.ar.core.Pose): Pose = Pose(
        position = Vec3(arPose.tx(), arPose.ty(), arPose.tz()),
        orientation = Quat(arPose.qw(), arPose.qx(), arPose.qy(), arPose.qz()).normalized(),
    )

    fun toArPose(pose: Pose): com.google.ar.core.Pose = com.google.ar.core.Pose(
        floatArrayOf(pose.position.x, pose.position.y, pose.position.z),
        floatArrayOf(pose.orientation.x, pose.orientation.y, pose.orientation.z, pose.orientation.w),
    )

    fun trackingMessage(frame: Frame): String? {
        val camera = frame.camera
        return when (camera.trackingState) {
            TrackingState.TRACKING -> null
            TrackingState.PAUSED -> when (camera.trackingFailureReason) {
                com.google.ar.core.TrackingFailureReason.INSUFFICIENT_LIGHT -> "Tracking paused: insufficient light."
                com.google.ar.core.TrackingFailureReason.EXCESSIVE_MOTION -> "Tracking paused: move the device more slowly."
                com.google.ar.core.TrackingFailureReason.INSUFFICIENT_FEATURES -> "Tracking paused: point at a textured surface."
                com.google.ar.core.TrackingFailureReason.CAMERA_UNAVAILABLE -> "Tracking paused: camera unavailable."
                else -> "Tracking paused: move the device to recover."
            }
            TrackingState.STOPPED -> "AR tracking stopped."
        }
    }

    fun planeOutlines(session: Session): List<ArPlaneOutline> {
        return try {
            val planes = session.getAllTrackables(Plane::class.java)
            val result = ArrayList<ArPlaneOutline>()
            for (plane in planes) {
                if (plane.trackingState != TrackingState.TRACKING) continue
                if (plane.subsumedBy != null) continue
                val type = plane.type
                if (type == Plane.Type.HORIZONTAL_DOWNWARD_FACING) continue
                val polygon = plane.polygon
                val count = polygon.remaining() / 2
                if (count < 3) continue
                val centerPose = plane.centerPose
                val pts = ArrayList<Vec3>(count + 1)
                polygon.rewind()
                for (i in 0 until count) {
                    val x = polygon.get()
                    val z = polygon.get()
                    val transformed = centerPose.transformPoint(floatArrayOf(x, 0f, z))
                    pts.add(Vec3(transformed[0], transformed[1], transformed[2]))
                }
                if (pts.isNotEmpty()) pts.add(pts.first())
                result.add(ArPlaneOutline(pts, vertical = type == Plane.Type.VERTICAL))
                if (result.size > 16) break
            }
            result
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun hitTest(frame: Frame, pixelX: Float, pixelY: Float): ArPlaneHit {
        return try {
            val hits = frame.hitTest(pixelX, pixelY)
            var untrackedPlane: Plane? = null
            for (hit in hits) {
                val trackable = hit.trackable
                if (trackable !is Plane) continue
                if (trackable.type == Plane.Type.HORIZONTAL_DOWNWARD_FACING) continue
                if (trackable.subsumedBy != null) continue
                if (trackable.trackingState != TrackingState.TRACKING) {
                    untrackedPlane = trackable
                    continue
                }
                val hitPose = hit.hitPose
                if (!trackable.isPoseInPolygon(hitPose)) continue
                val normalArray = trackable.centerPose.rotateVector(floatArrayOf(0f, 1f, 0f))
                val normal = Vec3(normalArray[0], normalArray[1], normalArray[2]).normalized()
                // Ensure the normal points into the open side of the room.
                val position = Vec3(hitPose.tx(), hitPose.ty(), hitPose.tz())
                val towardsCamera = (frame.camera.pose.let { Vec3(it.tx(), it.ty(), it.tz()) } - position)
                val orientedNormal = if (normal.dot(towardsCamera) < 0f) -normal else normal
                val vertical = trackable.type == Plane.Type.VERTICAL
                return ArPlaneHit(
                    valid = true,
                    position = position,
                    normal = if (vertical) orientedNormal else normal,
                    distanceMeters = hit.distance,
                    tracking = true,
                    verticalSurface = vertical,
                )
            }
            if (untrackedPlane != null) {
                ArPlaneHit(valid = false, tracking = false, reason = "The surface is not tracked yet. Move the device to scan it.")
            } else {
                ArPlaneHit(valid = false, reason = "No detected surface at that point. Scan a floor or wall and tap it.")
            }
        } catch (t: Throwable) {
            ArPlaneHit(valid = false, reason = "Surface detection failed: ${t.message ?: "unknown error"}")
        }
    }
}
