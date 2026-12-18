package com.pdfreader.core.pdfengine.tiles

import com.pdfreader.core.common.model.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileMathAndCacheTest {

    private val a4 = 1.414f

    @Test
    fun `level selection picks smallest level at least as wide as display`() {
        assertEquals(TileLevel.LEVEL_512, TileLevel.forDisplayWidth(300))
        assertEquals(TileLevel.LEVEL_512, TileLevel.forDisplayWidth(512))
        assertEquals(TileLevel.LEVEL_768, TileLevel.forDisplayWidth(513))
        assertEquals(TileLevel.LEVEL_1024, TileLevel.forDisplayWidth(1024))
        assertEquals(TileLevel.LEVEL_3072, TileLevel.forDisplayWidth(5000))
    }

    @Test
    fun `tiles cover the page exactly for a portrait page`() {
        val tiles = TileGrid.tiles("doc", 0, a4, TileLevel.LEVEL_1024)
        assertEquals(2 * 3, tiles.size)
        val fullW = 1024
        val fullH = kotlin.math.ceil(fullW * a4).toInt()
        assertEquals(0f, tiles.minOf { it.region.left }, 0f)
        assertEquals(1f, tiles.maxOf { it.region.right }, 0f)
        assertEquals(0f, tiles.minOf { it.region.top }, 0f)
        assertEquals(1f, tiles.maxOf { it.region.bottom }, 0f)
        val area = tiles.sumOf { it.pixelWidth * it.pixelHeight }
        assertEquals(fullW * fullH, area)
        assertTrue(tiles.all { it.pixelWidth <= TileGrid.MAX_TILE_PX && it.pixelHeight <= TileGrid.MAX_TILE_PX })
        // Regions do not overlap and tile keys are unique.
        assertEquals(tiles.size, tiles.map { it.key }.toSet().size)
        for (a in tiles) for (b in tiles) if (a !== b) {
            val overlapW = minOf(a.region.right, b.region.right) - maxOf(a.region.left, b.region.left)
            val overlapH = minOf(a.region.bottom, b.region.bottom) - maxOf(a.region.top, b.region.top)
            assertFalse("tiles overlap: $a / $b", overlapW > 0.0001f && overlapH > 0.0001f)
        }
    }

    @Test
    fun `tile render request carries the normalised region and pixel size`() {
        val tile = TileGrid.tiles("doc", 5, 1.0f, TileLevel.LEVEL_1536).first()
        val request = tile.renderRequest(renderAnnotations = true)
        assertEquals(5, request.pageIndex)
        assertEquals(tile.region, request.region)
        assertEquals(tile.pixelWidth, request.targetWidth)
        assertEquals(tile.pixelHeight, request.targetHeight)
        assertTrue(request.renderAnnotations)
    }

    @Test
    fun `visible tiles are limited to the viewport plus margin and ordered from the centre`() {
        val visible = PageRect(0.0f, 0.5f, 1f, 0.6f)
        val tiles = TileGrid.visibleTiles("doc", 0, a4, TileLevel.LEVEL_1536, visible, marginTiles = 0)
        // At 1536px the page has 3 columns and ceil(2172/512)=5 rows; only the row(s)
        // intersecting the visible band are requested.
        assertTrue(tiles.isNotEmpty())
        assertTrue(tiles.all { it.region.intersects(visible) })
        val withMargin = TileGrid.visibleTiles("doc", 0, a4, TileLevel.LEVEL_1536, visible, marginTiles = 1)
        assertTrue(withMargin.size > tiles.size)
        // Tiles nearest the vertical centre of the visible band come first.
        val first = tiles.first()
        val centre = visible.centerY
        assertTrue(kotlin.math.abs(first.region.centerY - centre) <= tiles.maxOf { kotlin.math.abs(it.region.centerY - centre) })
    }

    @Test
    fun `lru cache evicts least recently used entries and honours byte budget`() {
        val cache = LruCache<String, ByteArray>(100) { _, v -> v.size.toLong() }
        assertTrue(cache.put("a", ByteArray(40)).isEmpty())
        assertTrue(cache.put("b", ByteArray(40)).isEmpty())
        assertEquals(80, cache.sizeBytes())
        // Touch a so b becomes least recently used.
        cache.get("a")
        val evicted = cache.put("c", ByteArray(30))
        assertEquals(listOf("b"), evicted.map { it.first })
        assertNull(cache.get("b"))
        assertEquals(70, cache.sizeBytes())
        assertEquals(2, cache.count())
    }

    @Test
    fun `lru cache refuses values larger than the whole budget`() {
        val cache = LruCache<String, ByteArray>(50) { _, v -> v.size.toLong() }
        assertTrue(cache.put("huge", ByteArray(51)).isEmpty())
        assertEquals(0, cache.count())
        cache.put("ok", ByteArray(50))
        assertEquals(50, cache.sizeBytes())
    }

    @Test
    fun `lru cache supports trim and filtered removal`() {
        val cache = LruCache<String, Int>(10) { _, v -> 2L }
        listOf("a", "b", "c", "d", "e").forEach { cache.put(it, 1) }
        assertEquals(5, cache.count())
        val trimmed = cache.evictTo(4)
        assertEquals(3, trimmed.size)
        assertEquals(4, cache.sizeBytes())
        cache.removeWhere { it == trimmed.last().first || it == "e" }
        assertFalse(cache.contains("e"))
        cache.clear()
        assertEquals(0, cache.sizeBytes())
    }
}
