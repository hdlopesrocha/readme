package com.pdfreader.feature.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomPanMathTest {

    private val content = Size(500f, 800f)
    private val viewport = Size(400f, 800f)

    private fun contentPointAt(screen: Offset, zoom: Float, offset: Offset): Offset =
        (screen - Offset(viewport.width / 2f, viewport.height / 2f) - offset) / zoom

    @Test
    fun pinchAroundCentroidKeepsContentPointUnderFingers() {
        // At zoom 1 the page width (500) exceeds the viewport (400); start panned to the left edge.
        val startOffset = Offset(-50f, 0f)
        val centroid = Offset(120f, 300f)
        val before = contentPointAt(centroid, 1f, startOffset)

        val result = applyZoomPan(
            zoom = 1f,
            offset = startOffset,
            contentSize = content,
            viewportSize = viewport,
            zoomFactor = 2f,
            pan = Offset.Zero,
            centroid = centroid,
            minZoom = 0.4f,
            maxZoom = 5f,
        )

        assertEquals(2f, result.zoom, 0.0001f)
        val after = contentPointAt(centroid, result.zoom, result.offset)
        assertEquals(before.x, after.x, 0.01f)
        assertEquals(before.y, after.y, 0.01f)
    }

    @Test
    fun pinchWithFingersMovingMovesContentWithCentroid() {
        val centroid = Offset(150f, 350f)
        val pan = Offset(30f, -20f)
        val startOffset = Offset(0f, 40f)
        val before = contentPointAt(centroid, 1.5f, startOffset)
        val moved = centroid + pan

        val result = applyZoomPan(
            zoom = 1.5f,
            offset = startOffset,
            contentSize = content,
            viewportSize = viewport,
            zoomFactor = 1.25f,
            pan = pan,
            centroid = centroid,
            minZoom = 0.4f,
            maxZoom = 5f,
        )

        val after = contentPointAt(moved, result.zoom, result.offset)
        assertEquals(before.x, after.x, 0.01f)
        assertEquals(before.y, after.y, 0.01f)
    }

    @Test
    fun panOnlyTranslatesOffsetAndClampsToEdges() {
        val result = applyZoomPan(
            zoom = 2f,
            offset = Offset(0f, 0f),
            contentSize = content,
            viewportSize = viewport,
            zoomFactor = 1f,
            pan = Offset(1000f, 1000f),
            centroid = Offset(200f, 400f),
            minZoom = 0.4f,
            maxZoom = 5f,
        )
        // At zoom 2: scaled size 1000x1600 -> max pan X = (1000-400)/2 = 300, Y = (1600-800)/2 = 400.
        assertEquals(2f, result.zoom, 0.0001f)
        assertEquals(300f, result.offset.x, 0.001f)
        assertEquals(400f, result.offset.y, 0.001f)
    }

    @Test
    fun zoomOutBelowFitCentresContentWithoutInvalidClamp() {
        val result = applyZoomPan(
            zoom = 1f,
            offset = Offset(120f, -200f),
            contentSize = content,
            viewportSize = viewport,
            zoomFactor = 0.5f,
            pan = Offset.Zero,
            centroid = Offset(100f, 200f),
            minZoom = 0.4f,
            maxZoom = 5f,
        )
        assertEquals(0.5f, result.zoom, 0.0001f)
        assertEquals(Offset.Zero, result.offset)
    }

    @Test
    fun zoomFactorClampsAtLimits() {
        val zoomIn = applyZoomPan(
            zoom = 4f,
            offset = Offset.Zero,
            contentSize = content,
            viewportSize = viewport,
            zoomFactor = 3f,
            pan = Offset.Zero,
            centroid = Offset(10f, 10f),
            minZoom = 0.4f,
            maxZoom = 5f,
        )
        assertEquals(5f, zoomIn.zoom, 0.0001f)

        val zoomOut = applyZoomPan(
            zoom = 0.5f,
            offset = Offset.Zero,
            contentSize = content,
            viewportSize = viewport,
            zoomFactor = 0.1f,
            pan = Offset.Zero,
            centroid = Offset(10f, 10f),
            minZoom = 0.4f,
            maxZoom = 5f,
        )
        assertEquals(0.4f, zoomOut.zoom, 0.0001f)
    }

    @Test
    fun clampOffsetStaysZeroWhenScaledContentFitsViewport() {
        val clamped = clampOffset(Offset(300f, -300f), 0.75f, Size(300f, 500f), Size(400f, 800f))
        assertEquals(Offset.Zero, clamped)

        val valid = clampOffset(Offset(300f, -300f), 2f, Size(300f, 500f), Size(400f, 800f))
        // scaled 600x1000 -> maxX=100, maxY=100
        assertTrue(valid.x <= 100f && valid.y >= -100f)
        assertEquals(100f, valid.x, 0.001f)
        assertEquals(-100f, valid.y, 0.001f)
    }
}
