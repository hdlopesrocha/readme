package com.pdfreader.feature.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** A zoom level together with its centre-relative pan offset, both in viewport pixels. */
internal data class ZoomPanResult(val zoom: Float, val offset: Offset)

/**
 * Clamps a centre-relative pan offset so scaled content never leaves a gap at the edges of
 * the viewport. When the scaled content fits an axis, the offset on that axis becomes zero
 * (the content stays centred).
 */
internal fun clampOffset(offset: Offset, zoom: Float, contentSize: Size, viewportSize: Size): Offset {
    if (contentSize.width <= 0f || contentSize.height <= 0f || viewportSize.width <= 0f || viewportSize.height <= 0f) {
        return Offset.Zero
    }
    val safeZoom = if (zoom.isFinite() && zoom > 0f) zoom else 1f
    val maxX = ((contentSize.width * safeZoom - viewportSize.width) / 2f).coerceAtLeast(0f)
    val maxY = ((contentSize.height * safeZoom - viewportSize.height) / 2f).coerceAtLeast(0f)
    // Avoid -0.0f when an axis has no pan range (Offset.Zero compares by packed bits).
    val x = if (maxX == 0f) 0f else offset.x.coerceIn(-maxX, maxX)
    val y = if (maxY == 0f) 0f else offset.y.coerceIn(-maxY, maxY)
    return Offset(x, y)
}

/**
 * Applies a pinch/pan delta around [centroid] (viewport pixels) to content of unscaled
 * [contentSize] centred in [viewportSize].
 *
 * Transform model used by the viewers (matching a centred `graphicsLayer` with scale and
 * translation):
 *
 *     screen = viewportCentre + (contentPoint - contentCentre) * zoom + offset
 *
 * The content point currently under the fingers is kept under the moved centroid
 * (`centroid + pan`) while the zoom changes. Both focal zooming and plain panning (with
 * `zoomFactor = 1f`) go through this one function, and the result is clamped so the content
 * cannot be dragged past its edges.
 */
internal fun applyZoomPan(
    zoom: Float,
    offset: Offset,
    contentSize: Size,
    viewportSize: Size,
    zoomFactor: Float,
    pan: Offset,
    centroid: Offset,
    minZoom: Float,
    maxZoom: Float,
): ZoomPanResult {
    val safeZoom = if (zoom.isFinite() && zoom > 0f) zoom else 1f
    val safeFactor = if (zoomFactor.isFinite() && zoomFactor > 0f) zoomFactor else 1f
    val newZoom = (safeZoom * safeFactor).coerceIn(minZoom, maxZoom)
    if (contentSize.width <= 0f || contentSize.height <= 0f || viewportSize.width <= 0f || viewportSize.height <= 0f) {
        return ZoomPanResult(newZoom, Offset.Zero)
    }
    if (!centroid.x.isFinite() || !centroid.y.isFinite()) {
        return ZoomPanResult(newZoom, clampOffset(offset, newZoom, contentSize, viewportSize))
    }
    val vpCenter = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
    // Content position (relative to the content centre) that is currently under the centroid.
    val contentPoint = (centroid - vpCenter - offset) / safeZoom
    val movedCentroid = centroid + pan
    val desiredOffset = movedCentroid - vpCenter - contentPoint * newZoom
    return ZoomPanResult(newZoom, clampOffset(desiredOffset, newZoom, contentSize, viewportSize))
}
