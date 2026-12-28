package com.pdfreader.feature.spatial

import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.feature.spatial.math.Mat4
import com.pdfreader.feature.spatial.math.OrientationMath
import com.pdfreader.feature.spatial.math.Pose
import com.pdfreader.feature.spatial.math.PoseFusion
import com.pdfreader.feature.spatial.math.Quat
import com.pdfreader.feature.spatial.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialMathTest {

    @Test
    fun yawPitchRollRoundTripsThroughMatrix() {
        val q = Quat.fromYawPitchRoll(37f, -12f, 9f)
        val angles = OrientationMath.fromQuaternion(q)
        assertEquals(37f, angles.yawDeg, 0.05f)
        assertEquals(-12f, angles.pitchDeg, 0.05f)
        assertEquals(9f, angles.rollDeg, 0.1f)
    }

    @Test
    fun clockwiseYawTurnsRightAndPitchLooksUp() {
        val right = Pose.fromYawPitchRoll(90f, 0f, 0f).forward()
        assertEquals(1f, right.x, 0.001f)
        assertEquals(0f, right.y, 0.001f)
        assertEquals(0f, right.z, 0.001f)
        val up = Pose.fromYawPitchRoll(0f, 90f, 0f).forward()
        assertEquals(0f, up.x, 0.001f)
        assertEquals(1f, up.y, 0.001f)
        assertEquals(0f, up.z, 0.001f)
        assertEquals(90f, Pose.fromYawPitchRoll(90f, 0f, 0f).yawDegrees(), 0.01f)
    }

    @Test
    fun orientationFromAndroidRotationVectorMatrix() {
        // 90° clockwise (turn right) around the world up axis: R_y(-90°).
        val q = Quat.fromAxisAngle(Vec3.UP, -90f)
        val angles = OrientationMath.fromRotationMatrix(q.toRotationMatrix())
        assertEquals(90f, angles.yawDeg, 0.05f)
        assertEquals(0f, angles.pitchDeg, 0.05f)
        assertEquals(0f, angles.rollDeg, 0.05f)
    }

    @Test
    fun androidEnuMatrixIsConvertedToYUpWorldConvention() {
        // Device held upright facing north: Android ENU rotation matrix has columns X=east, Y=up, Z=south.
        val androidEnu = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f,
        )
        val our = OrientationMath.convertAndroidWorldMatrix(androidEnu)
        val angles = OrientationMath.fromRotationMatrix(our)
        assertEquals(0f, angles.yawDeg, 0.01f)
        assertEquals(0f, angles.pitchDeg, 0.01f)
        assertEquals(0f, angles.rollDeg, 0.01f)

        // Device lying flat screen-up: camera points down -> pitch = -90°.
        val flat = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f,
        )
        val flatAngles = OrientationMath.fromRotationMatrix(OrientationMath.convertAndroidWorldMatrix(flat))
        assertEquals(-90f, flatAngles.pitchDeg, 0.01f)
    }

    @Test
    fun poseFusionCorrectsGyroDriftAndResetsOnDiscontinuity() {
        val fusion = PoseFusion(correctionGain = 0.25f, discontinuityThresholdDeg = 45f)
        fusion.reset(0f)
        // Integrate 20° of drift with a stationary orientation sensor.
        var yaw = 0f
        repeat(20) { yaw = fusion.integrateGyro(10f, 0.1f) }
        assertEquals(20f, yaw, 0.01f)
        // Platform orientation says 0; fusion must converge back toward it.
        repeat(20) { yaw = fusion.updateOrientation(0f) }
        assertTrue(yaw < 4f)
        // A 120° jump is treated as a discontinuity and snaps rather than accumulating error.
        val resetsBefore = fusion.discontinuityResets
        yaw = fusion.updateOrientation(120f)
        assertEquals(120f, yaw, 0.01f)
        assertEquals(resetsBefore + 1, fusion.discontinuityResets)
    }

    @Test
    fun perspectiveAndViewMatricesProduceValidClipCoordinates() {
        val p = Mat4.perspective(60f, 1f, 0.1f, 100f)
        val v = Mat4.view(Pose())
        val m = Mat4.multiply(p, v)
        // Model at z = -2, point at origin of unit quad -> clip (0,0,z,w).
        val model = Mat4.model(Vec3(0f, 0f, -2f), Quat.IDENTITY, 1f, 1f, 1f)
        val mv = Mat4.multiply(m, model)
        val clipX = mv[12]
        val clipY = mv[13]
        val clipW = mv[15]
        assertEquals(0f, clipX, 0.0001f)
        assertEquals(0f, clipY, 0.0001f)
        assertTrue(clipW > 1.9f && clipW < 2.1f)
    }

    @Test
    fun readerFacingTurnsUprightPageTowardCamera() {
        val placement = com.pdfreader.feature.spatial.scene.SpatialPagePlacement(
            pageIndex = 0,
            localPosition = Vec3(0f, 0f, -2f),
            localOrientation = Quat.IDENTITY,
            localRollDegrees = 0f,
            widthMeters = 1f,
            heightMeters = 1.4f,
            slot = com.pdfreader.feature.spatial.scene.PageSlotKind.CURRENT,
        )
        val workspace = Pose()
        val camera = Pose(position = Vec3(1f, 0f, -1f))
        val worldLocked = com.pdfreader.feature.spatial.scene.SpatialLayoutEngine.resolveWorld(
            placement, workspace, null, PagePosture.WORLD_LOCKED, camera,
        )
        val normalLocked = worldLocked.orientation.rotate(Vec3(0f, 0f, 1f))
        assertEquals(0f, normalLocked.x, 0.001f)
        assertEquals(1f, normalLocked.z, 0.001f)

        val facing = com.pdfreader.feature.spatial.scene.SpatialLayoutEngine.resolveWorld(
            placement, workspace, null, PagePosture.READER_FACING, camera,
        )
        val normal = facing.orientation.rotate(Vec3(0f, 0f, 1f))
        // Page at (0,0,-2), camera at (1,0,-1): horizontal direction is (+1,0,+1)/sqrt(2).
        assertEquals(0.7071f, normal.x, 0.01f)
        assertEquals(0f, normal.y, 0.01f)
        assertEquals(0.7071f, normal.z, 0.01f)
    }

    @Test
    fun rayPickingHitsCentreAndMissesOutside() {
        val page = com.pdfreader.feature.spatial.scene.PageWorldTransform(
            pageIndex = 3,
            position = Vec3(0f, 0f, -2f),
            orientation = Quat.IDENTITY,
            widthMeters = 1f,
            heightMeters = 2f,
        )
        val camera = Pose()
        val tanHalf = kotlin.math.tan(Math.toRadians(60.0) / 2.0).toFloat()
        val centreRay = com.pdfreader.feature.spatial.scene.SpatialPicker.screenRay(0f, 0f, camera, tanHalf, tanHalf)
        val hit = com.pdfreader.feature.spatial.scene.SpatialPicker.pick(listOf(page), centreRay)
        assertNotNull(hit)
        assertEquals(3, hit!!.pageIndex)
        assertEquals(0.5f, hit.u, 0.001f)
        assertEquals(0.5f, hit.v, 0.001f)
        assertEquals(2f, hit.distanceMeters, 0.001f)

        val farRay = com.pdfreader.feature.spatial.scene.SpatialPicker.screenRay(0.95f, 0.95f, camera, tanHalf, tanHalf)
        assertNull(com.pdfreader.feature.spatial.scene.SpatialPicker.pick(listOf(page), farRay))
    }

    @Test
    fun placementValidatorRejectsUntrackedAndTooCloseSurfaces() {
        val camera = Vec3(0f, 1.5f, 0f)
        val untracked = com.pdfreader.feature.spatial.scene.PlacementCandidate(
            surfacePosition = Vec3(0f, 0f, -1.5f),
            surfaceNormal = Vec3.UP,
            tracking = false,
            distanceMeters = 1.5f,
        )
        assertFalse(com.pdfreader.feature.spatial.scene.PlacementValidator.validate(untracked, 0.75f, camera).valid)

        val tooFar = com.pdfreader.feature.spatial.scene.PlacementCandidate(
            surfacePosition = Vec3(0f, 0f, -6f),
            surfaceNormal = Vec3.UP,
            tracking = true,
            distanceMeters = 6f,
        )
        assertFalse(com.pdfreader.feature.spatial.scene.PlacementValidator.validate(tooFar, 0.75f, camera).valid)

        val floor = com.pdfreader.feature.spatial.scene.PlacementCandidate(
            surfacePosition = Vec3(0f, 0f, -2f),
            surfaceNormal = Vec3.UP,
            tracking = true,
            distanceMeters = 2f,
        )
        val floorResult = com.pdfreader.feature.spatial.scene.PlacementValidator.validate(floor, 0.75f, camera)
        assertTrue(floorResult.valid)
        // Bottom edge rests on the floor: centre is raised by half the page height plus clearance.
        assertEquals(0.75f / 2f + 0.03f, floorResult.pageCenter!!.y, 0.001f)

        val wall = com.pdfreader.feature.spatial.scene.PlacementCandidate(
            surfacePosition = Vec3(0f, 1.5f, -2f),
            surfaceNormal = Vec3(0f, 0f, 1f),
            tracking = true,
            distanceMeters = 2f,
        )
        val wallResult = com.pdfreader.feature.spatial.scene.PlacementValidator.validate(wall, 0.75f, camera)
        assertTrue(wallResult.valid)
        // Offset slightly toward the camera, away from the wall.
        assertTrue(wallResult.pageCenter!!.z > -2f && wallResult.pageCenter!!.z < -1.9f)
    }
}
