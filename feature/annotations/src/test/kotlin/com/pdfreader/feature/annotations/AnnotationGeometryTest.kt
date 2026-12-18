package com.pdfreader.feature.annotations

import com.pdfreader.core.common.model.PageRect
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnotationGeometryTest {

    @Test
    fun `normalize converts page pixels to zoom independent coordinates`() {
        val rect = AnnotationGeometry.normalize(100f, 200f, 300f, 500f, pageWidth = 600f, pageHeight = 800f)
        assertEquals(1f / 6f, rect.left, 0.0001f)
        assertEquals(0.25f, rect.top, 0.0001f)
        assertEquals(0.5f, rect.right, 0.0001f)
        assertEquals(0.625f, rect.bottom, 0.0001f)
        // Doubling the zoom (page rendered twice as large) yields the same normalised rectangle.
        val zoomed = AnnotationGeometry.normalize(200f, 400f, 600f, 1000f, pageWidth = 1200f, pageHeight = 1600f)
        assertEquals(rect, zoomed)
    }

    @Test
    fun `drag rectangle handles any drag direction and clamps to the page`() {
        val reversed = AnnotationGeometry.dragRect(300f, 500f, 100f, 200f, 600f, 800f)
        assertEquals(AnnotationGeometry.normalize(100f, 200f, 300f, 500f, 600f, 800f), reversed)
        val outside = AnnotationGeometry.dragRect(-50f, -10f, 700f, 900f, 600f, 800f)
        assertEquals(PageRect(0f, 0f, 1f, 1f), outside)
        assertEquals(PageRect.EMPTY, AnnotationGeometry.dragRect(0f, 0f, 10f, 10f, 0f, 800f))
    }

    @Test
    fun `normalised rectangles convert back to page pixels at any zoom`() {
        val rect = PageRect(0.1f, 0.2f, 0.6f, 0.7f)
        val small = AnnotationGeometry.toPagePixels(rect, 500f, 700f)
        val large = AnnotationGeometry.toPagePixels(rect, 1000f, 1400f)
        assertEquals(50f, small.left, 0.001f)
        assertEquals(140f, small.top, 0.001f)
        assertEquals(300f, small.right, 0.001f)
        assertEquals(490f, small.bottom, 0.001f)
        assertEquals(small.left * 2f, large.left, 0.001f)
        assertEquals(small.bottom * 2f, large.bottom, 0.001f)
    }
}
