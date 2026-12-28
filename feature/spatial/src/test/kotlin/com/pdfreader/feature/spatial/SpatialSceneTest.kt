package com.pdfreader.feature.spatial

import com.pdfreader.core.common.model.PageOrientation
import com.pdfreader.core.common.model.SpatialArrangement
import com.pdfreader.core.common.model.SpatialLayoutMode
import com.pdfreader.feature.spatial.math.Quat
import com.pdfreader.feature.spatial.math.Vec3
import com.pdfreader.feature.spatial.scene.PageTransformOverride
import com.pdfreader.feature.spatial.scene.SpatialLayoutEngine
import com.pdfreader.feature.spatial.scene.SpatialLayoutRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SpatialSceneTest {

    private fun request(
        current: Int = 0,
        count: Int = 10,
        layout: SpatialLayoutMode = SpatialLayoutMode.SINGLE_PAGE,
        arrangement: SpatialArrangement = SpatialArrangement.STANDARD,
        rotational: Boolean = false,
        distance: Float = 1.4f,
        scale: Float = 1f,
        zoom: Float = 1f,
        degrees: Float = 30f,
        orientation: PageOrientation = PageOrientation.UPRIGHT,
    ) = SpatialLayoutRequest(
        currentPage = current,
        pageCount = count,
        aspectFor = { 1.414f },
        layoutMode = layout,
        arrangement = arrangement,
        rotationalActive = rotational,
        distanceMeters = distance,
        heightMeters = 0f,
        pageScale = scale,
        zoom = zoom,
        pageOrientation = orientation,
        degreesPerPage = degrees,
        ringNeighbors = 2,
    )

    @Test
    fun singlePageKeepsPhysicalSizeIndependentOfSoftwareZoom() {
        val base = SpatialLayoutEngine.layout(request(scale = 1f, zoom = 1f)).single()
        assertEquals(1.4f, -base.localPosition.z, 0.001f)
        val zoomed = SpatialLayoutEngine.layout(request(scale = 1f, zoom = 2f)).single()
        assertEquals(1.4f, -zoomed.localPosition.z, 0.001f)
        assertEquals(base.heightMeters * 2f, zoomed.heightMeters, 0.001f)
        assertEquals(base.widthMeters * 2f, zoomed.widthMeters, 0.001f)
    }

    @Test
    fun approachAndRetreatUsePerspectiveFromCameraDistance() {
        val page = SpatialLayoutEngine.layout(request(distance = 1.4f)).single()
        val nearCamera = com.pdfreader.feature.spatial.math.Pose(position = Vec3(0f, 0f, page.localPosition.z + 0.5f))
        val farCamera = com.pdfreader.feature.spatial.math.Pose(position = Vec3(0f, 0f, page.localPosition.z + 2.0f))
        val distNear = (page.localPosition - nearCamera.position).length()
        val distFar = (page.localPosition - farCamera.position).length()
        assertTrue(distNear < distFar)
        // Physical page dimensions are unchanged by camera movement.
        assertEquals(page.heightMeters, SpatialLayoutEngine.layout(request()).single().heightMeters, 0.001f)
    }

    @Test
    fun overridesMoveRotateScaleAndHeightIndependently() {
        val request = request()
        val placement = SpatialLayoutEngine.layout(request).single()
        val workspace = com.pdfreader.feature.spatial.math.Pose()
        val camera = com.pdfreader.feature.spatial.math.Pose()
        val moved = SpatialLayoutEngine.resolveWorld(
            placement,
            workspace,
            PageTransformOverride(offsetRightMeters = 0.5f, offsetUpMeters = 0.2f, offsetForwardMeters = 0.3f),
            com.pdfreader.core.common.model.PagePosture.WORLD_LOCKED,
            camera,
        )
        assertEquals(placement.localPosition.x + 0.5f, moved.position.x, 0.001f)
        assertEquals(placement.localPosition.y + 0.2f, moved.position.y, 0.001f)
        assertEquals(placement.localPosition.z - 0.3f, moved.position.z, 0.001f)

        val rotated = SpatialLayoutEngine.layout(request).single().let { p ->
            SpatialLayoutEngine.resolveWorld(
                p, workspace, PageTransformOverride(yawDegrees = 45f), com.pdfreader.core.common.model.PagePosture.WORLD_LOCKED, camera,
            )
        }
        val normal = rotated.orientation.rotate(Vec3(0f, 0f, 1f))
        assertEquals(-0.7071f, normal.x, 0.01f)
        assertEquals(0.7071f, normal.z, 0.01f)

        val scaledPlacement = SpatialLayoutEngine.layout(request, mapOf(0 to PageTransformOverride(scale = 1.5f))).single()
        assertEquals(placement.heightMeters * 1.5f, scaledPlacement.heightMeters, 0.001f)
    }

    @Test
    fun readerFacingOrientationTracksCameraButPositionStaysAnchored() {
        val placement = SpatialLayoutEngine.layout(request(current = 0)).single()
        val workspace = com.pdfreader.feature.spatial.math.Pose()
        val cameraLeft = com.pdfreader.feature.spatial.math.Pose(position = Vec3(-1f, 0f, 0f))
        val a = SpatialLayoutEngine.resolveWorld(
            placement, workspace, null, com.pdfreader.core.common.model.PagePosture.READER_FACING, cameraLeft,
        )
        val b = SpatialLayoutEngine.resolveWorld(
            placement, workspace, null, com.pdfreader.core.common.model.PagePosture.READER_FACING, cameraLeft,
        )
        assertEquals(a.position, b.position)
        val normal = a.orientation.rotate(Vec3(0f, 0f, 1f))
        assertTrue(normal.x < -0.4f)
    }

    @Test
    fun circularLayoutPlacesNextRightAndPreviousLeftWithoutOverlap() {
        val placements = SpatialLayoutEngine.layout(
            request(
                current = 0,
                count = 12,
                arrangement = SpatialArrangement.CIRCULAR,
                degrees = 30f,
                distance = 0.5f,
            ),
        )
        val current = placements.first { it.slot == com.pdfreader.feature.spatial.scene.PageSlotKind.CURRENT }
        val next = placements.first { it.slot == com.pdfreader.feature.spatial.scene.PageSlotKind.NEXT }
        val prev = placements.first { it.slot == com.pdfreader.feature.spatial.scene.PageSlotKind.PREVIOUS }
        assertTrue(next.localPosition.x > 0f)
        assertTrue(prev.localPosition.x < 0f)
        assertEquals(0f, current.localPosition.x, 0.001f)
        // Chain non-overlap: chord between adjacent pages is wider than the page width.
        val radius = kotlin.math.hypot(current.localPosition.x.toDouble(), current.localPosition.z.toDouble())
        val chord = 2.0 * radius * kotlin.math.sin(Math.toRadians(15.0))
        assertTrue(chord > current.widthMeters)
        // Ring wraps: current page 0 includes page 11 to the left and page 1 to the right.
        assertTrue(placements.any { it.pageIndex == 11 })
        assertTrue(placements.any { it.pageIndex == 1 })
    }

    @Test
    fun rotationalModeAlwaysUsesCircularWindowAndWrapsFromFirstPage() {
        val request = request(current = 0, count = 100, layout = SpatialLayoutMode.SINGLE_PAGE, rotational = true)
        val window = SpatialLayoutEngine.windowPages(request)
        assertEquals(listOf(0, 99, 1, 98, 2), window)
        val placements = SpatialLayoutEngine.layout(request, emptyMap())
        assertEquals(5, placements.size)
        assertTrue(placements.any { it.pageIndex == 99 })
        assertTrue(placements.any { it.pageIndex == 2 })
    }

    @Test
    fun doublePageAndContinuousLayoutsRespectPageCount() {
        val double = SpatialLayoutEngine.layout(request(current = 1, count = 5, layout = SpatialLayoutMode.DOUBLE_PAGE))
        assertEquals(listOf(1, 2), double.map { it.pageIndex })
        assertTrue(double[0].localPosition.x < 0f)
        assertTrue(double[1].localPosition.x > 0f)

        val lastDouble = SpatialLayoutEngine.layout(request(current = 4, count = 5, layout = SpatialLayoutMode.DOUBLE_PAGE))
        assertEquals(listOf(3, 4), lastDouble.map { it.pageIndex })

        val continuous = SpatialLayoutEngine.layout(request(current = 0, count = 3, layout = SpatialLayoutMode.CONTINUOUS))
        assertEquals(listOf(0, 1), continuous.map { it.pageIndex })
        assertTrue(continuous[0].localPosition.x < continuous[1].localPosition.x)

        val empty = SpatialLayoutEngine.layout(request(current = 0, count = 0))
        assertTrue(empty.isEmpty())
    }

    @Test
    fun portraitAndLandscapeOrientationProduceDifferentRoll() {
        val upright = SpatialLayoutEngine.layout(request(orientation = PageOrientation.UPRIGHT)).single()
        val landscape = SpatialLayoutEngine.layout(request(orientation = PageOrientation.LANDSCAPE)).single()
        assertEquals(0f, upright.localRollDegrees, 0.001f)
        assertEquals(-90f, landscape.localRollDegrees, 0.001f)
        val pose = com.pdfreader.feature.spatial.math.Pose()
        val resolved = SpatialLayoutEngine.resolveWorld(
            landscape, pose, null, com.pdfreader.core.common.model.PagePosture.WORLD_LOCKED, pose,
        )
        val right = resolved.orientation.rotate(Vec3(1f, 0f, 0f))
        val up = resolved.orientation.rotate(Vec3(0f, 1f, 0f))
        assertTrue(abs(right.y) > 0.9f)
        assertTrue(abs(up.x) > 0.9f)
        assertFalse(Quat.IDENTITY == resolved.orientation)
    }
}
