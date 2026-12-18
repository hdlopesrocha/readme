package com.pdfreader.core.pdfengine.tiles

import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.pdfengine.engine.PdfRenderRequest
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Resolution levels for tile rendering. A level names the full-page pixel width used to
 * rasterise the page; the viewer picks the smallest level that is at least as wide as the
 * page is displayed on screen.
 */
enum class TileLevel(val fullWidthPx: Int) {
    LEVEL_512(512),
    LEVEL_768(768),
    LEVEL_1024(1024),
    LEVEL_1536(1536),
    LEVEL_2048(2048),
    LEVEL_3072(3072);

    companion object {
        fun forDisplayWidth(displayWidthPx: Int): TileLevel =
            entries.firstOrNull { it.fullWidthPx >= displayWidthPx } ?: LEVEL_3072
    }
}

data class TileKey(
    val documentId: String,
    val pageIndex: Int,
    val level: TileLevel,
    val col: Int,
    val row: Int,
    val cols: Int,
    val rows: Int,
)

/**
 * A single tile render request: document id, page index, tile coordinates, resolution level
 * and a derived normalised region and pixel size. The rendering state (empty/loading/ready/
 * error) belongs to the presentation layer and is tracked per key by the viewer.
 */
data class TileSpec(
    val key: TileKey,
    val region: PageRect,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val pageAspect: Float,
) {
    val documentId: String get() = key.documentId
    val pageIndex: Int get() = key.pageIndex
    val level: TileLevel get() = key.level

    fun renderRequest(renderAnnotations: Boolean = false): PdfRenderRequest =
        PdfRenderRequest(
            pageIndex = key.pageIndex,
            region = region,
            targetWidth = pixelWidth,
            targetHeight = pixelHeight,
            renderAnnotations = renderAnnotations,
        )
}

enum class TileState { EMPTY, LOADING, READY, ERROR }

enum class TileTier { VISIBLE, ADJACENT }

object TileGrid {
    const val MAX_TILE_PX = 512

    /** Builds the tile grid of a page for a resolution level and page aspect ratio (h / w). */
    fun tiles(documentId: String, pageIndex: Int, pageAspect: Float, level: TileLevel): List<TileSpec> {
        val aspect = pageAspect.coerceIn(0.2f, 8f)
        val fullW = level.fullWidthPx
        val fullH = ceil(fullW * aspect).toInt().coerceAtLeast(1)
        val cols = ceil(fullW / MAX_TILE_PX.toDouble()).toInt().coerceAtLeast(1)
        val rows = ceil(fullH / MAX_TILE_PX.toDouble()).toInt().coerceAtLeast(1)
        val tileW = ceil(fullW / cols.toDouble()).toInt()
        val tileH = ceil(fullH / rows.toDouble()).toInt()
        val result = ArrayList<TileSpec>(cols * rows)
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val leftPx = col * tileW
                val topPx = row * tileH
                val rightPx = minOf(fullW, leftPx + tileW)
                val bottomPx = minOf(fullH, topPx + tileH)
                if (rightPx <= leftPx || bottomPx <= topPx) continue
                val key = TileKey(documentId, pageIndex, level, col, row, cols, rows)
                result.add(
                    TileSpec(
                        key = key,
                        region = PageRect(
                            leftPx.toFloat() / fullW,
                            topPx.toFloat() / fullH,
                            rightPx.toFloat() / fullW,
                            bottomPx.toFloat() / fullH,
                        ),
                        pixelWidth = rightPx - leftPx,
                        pixelHeight = bottomPx - topPx,
                        pageAspect = aspect,
                    ),
                )
            }
        }
        return result
    }

    /**
     * Tiles intersecting [visible] (normalised page coordinates) expanded by [marginTiles]
     * tiles, ordered by distance from the visible centre so the most central tiles render
     * first.
     */
    fun visibleTiles(
        documentId: String,
        pageIndex: Int,
        pageAspect: Float,
        level: TileLevel,
        visible: PageRect,
        marginTiles: Int = 1,
    ): List<TileSpec> {
        val all = tiles(documentId, pageIndex, pageAspect, level)
        if (all.isEmpty()) return emptyList()
        val cols = all.first().key.cols
        val rows = all.first().key.rows
        val v = visible.clamp01()
        val c0 = (floor(v.left * cols).toInt() - marginTiles).coerceIn(0, cols - 1)
        val c1 = (ceil(v.right * cols).toInt() - 1 + marginTiles).coerceIn(0, cols - 1)
        val r0 = (floor(v.top * rows).toInt() - marginTiles).coerceIn(0, rows - 1)
        val r1 = (ceil(v.bottom * rows).toInt() - 1 + marginTiles).coerceIn(0, rows - 1)
        return all
            .filter { it.key.col in c0..c1 && it.key.row in r0..r1 }
            .sortedBy { spec ->
                val dx = spec.region.centerX - v.centerX
                val dy = spec.region.centerY - v.centerY
                dx * dx + dy * dy
            }
    }
}
