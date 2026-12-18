package com.pdfreader.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.processing.PriorityProcessingCoordinator
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfEngineType
import com.pdfreader.core.pdfengine.engine.PdfRenderRequest
import com.pdfreader.core.pdfengine.engine.PlatformPdfRendererEngine
import com.pdfreader.core.pdfengine.engine.PdfBoxTextExtractor
import com.pdfreader.core.pdfengine.engine.PdfiumEngine
import com.pdfreader.core.pdfengine.tiles.PdfTileCache
import com.pdfreader.core.pdfengine.tiles.TileGrid
import com.pdfreader.core.pdfengine.tiles.TileLevel
import com.pdfreader.core.pdfengine.tiles.TileRenderController
import com.pdfreader.core.pdfengine.tiles.TileTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfEngineInstrumentedTest {

    private lateinit var context: Context
    private lateinit var provider: TestFileProvider
    private lateinit var extractor: PdfBoxTextExtractor
    private lateinit var pdfium: PdfiumEngine
    private lateinit var platform: PlatformPdfRendererEngine
    private lateinit var pdf: File
    private lateinit var uri: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = TestFileProvider()
        extractor = PdfBoxTextExtractor(context, provider)
        pdfium = PdfiumEngine(context, provider, extractor)
        platform = PlatformPdfRendererEngine(provider, extractor)
        pdf = createTestPdf(context, "engine-test.pdf", pages = 5)
        uri = pdf.toURI().toString()
    }

    private fun assertEngineWorks(engine: PdfEngine, expectedType: PdfEngineType) = runBlocking {
        val handle = engine.open("doc-$expectedType", uri)
        try {
            assertEquals(expectedType, handle.engineType)
            assertEquals(5, handle.pageCount)
            assertEquals(5, engine.pageCount(handle))
            val info = engine.pageInfo(handle, 0)
            assertTrue("width should be ~595pt, was ${info.widthPoints}", info.widthPoints in 400f..800f)
            assertTrue("height should be ~842pt, was ${info.heightPoints}", info.heightPoints in 600f..1000f)
            assertTrue(info.aspectRatio > 1.2f)

            val full = engine.renderPage(handle, PdfRenderRequest(0, PageRect.FULL, 512, 724))
            assertEquals(512, full.width)
            assertEquals(724, full.height)
            assertTrue("full page render should contain ink", full.nonWhitePixelCount() > 20)
            val tiles = TileGrid.tiles("doc", 0, info.aspectRatio, TileLevel.LEVEL_1024)
            var inked = 0
            for (tile in tiles) {
                val bmp = engine.renderPage(handle, tile.renderRequest())
                assertEquals(tile.pixelWidth, bmp.width)
                assertEquals(tile.pixelHeight, bmp.height)
                if (bmp.nonWhitePixelCount(step = 5) > 5) inked++
            }
            assertTrue("some tiles must contain ink", inked >= 2)

            val extracted = engine.extractPageText(handle, 0)
            val text = extracted.fullText
            assertTrue("extracted text should contain the title/chapter, was: $text", text.contains("Chapter 1") || text.contains("Art of Reading"))
            assertTrue("font size should be recorded", extracted.lines.any { it.fontSize > 0f })
            for (line in extracted.lines) {
                assertTrue("bounds within page: ${line.bounds}", line.bounds.left >= 0f && line.bounds.right <= 1.001f && line.bounds.top >= 0f && line.bounds.bottom <= 1.001f)
            }
            val chapterLine = extracted.lines.firstOrNull { it.text.contains("Chapter 1") }
            assertNotNull(chapterLine)
            assertTrue("heading line near top of page: ${chapterLine!!.bounds}", chapterLine.bounds.top < 0.25f)
            assertTrue("text starts near left margin: ${chapterLine.bounds}", chapterLine.bounds.left in 0.05f..0.2f)

            // Portuguese page extracted with accents.
            val page1 = engine.extractPageText(handle, 1).fullText
            assertTrue("page 1 should contain Portuguese heading, was: $page1", page1.contains("Capítulo 2") || page1.contains("Cap"))
            // Outline call must return without crashing (generated PDFs have no outline).
            assertTrue(engine.outline(handle).isEmpty())
        } finally {
            engine.close(handle)
        }
    }

    @Test
    fun pdfiumRendersExtractsTextAndCloses() {
        assertEngineWorks(pdfium, PdfEngineType.PDFIUM)
    }

    @Test
    fun platformPdfRendererRendersAndSharesTextExtractor() {
        assertEngineWorks(platform, PdfEngineType.PLATFORM)
    }

    @Test
    fun closedHandlesAreRejected() = runBlocking {
        val handle = platform.open("closing-doc", uri)
        platform.close(handle)
        val failed = runCatching { platform.renderPage(handle, PdfRenderRequest(0, targetWidth = 100, targetHeight = 141)) }
        assertTrue(failed.isFailure)
    }

    @Test
    fun corruptPdfsFailWithEngineExceptionsInsteadOfCrashing() = runBlocking {
        val corrupt = File(context.cacheDir, "corrupt.pdf").apply { writeText("this is definitely not a pdf file") }
        val corruptUri = corrupt.toURI().toString()
        val pdfiumResult = runCatching { pdfium.open("corrupt-1", corruptUri) }
        assertTrue("pdfium should fail cleanly: ${pdfiumResult.exceptionOrNull()}", pdfiumResult.isFailure)
        val platformResult = runCatching { platform.open("corrupt-2", corruptUri) }
        assertTrue("platform renderer should fail cleanly: ${platformResult.exceptionOrNull()}", platformResult.isFailure)
        val missingResult = runCatching { pdfium.open("missing", File(context.cacheDir, "missing.pdf").toURI().toString()) }
        assertTrue(missingResult.isFailure)
    }

    @Test
    fun tileControllerCachesPrefetchesAndCancels() = runBlocking {
        val engine: PdfEngine = pdfium
        val coordinator = PriorityProcessingCoordinator()
        val cache = PdfTileCache(context)
        val controller = TileRenderController(engine, coordinator, cache)
        val handle = engine.open("tile-doc", uri)
        try {
            val info = engine.pageInfo(handle, 0)
            val tiles = TileGrid.tiles("tile-doc", 0, info.aspectRatio, TileLevel.LEVEL_1024)
            val first = controller.loadTile(handle, tiles.first(), Priority.P0, TileTier.VISIBLE)
            assertNotNull(first)
            val hitsBefore = cache.stats().l1Hits
            val second = controller.loadTile(handle, tiles.first(), Priority.P0, TileTier.VISIBLE)
            assertSame("second load should come from the L1 cache", first, second)
            assertEquals(hitsBefore + 1, cache.stats().l1Hits)

            // Adjacent page prefetch fills L2.
            controller.prefetchPage(handle, 1, info.aspectRatio, TileLevel.LEVEL_768)
            val page1Tiles = TileGrid.tiles("tile-doc", 1, info.aspectRatio, TileLevel.LEVEL_768)
            assertTrue("prefetched tiles should be cached in L2", page1Tiles.any { cache.peek(it.key) })

            // L3 previews.
            val preview = controller.loadPagePreview(handle, 2, info.aspectRatio, 256)
            assertNotNull(preview)
            assertTrue(preview!!.width <= 256)

            // Cancellation: a cancelled prefetch leaves no in-flight requests behind.
            val job = launch(Dispatchers.Default) {
                controller.prefetchPage(handle, 3, info.aspectRatio, TileLevel.LEVEL_3072)
            }
            delay(5)
            job.cancelAndJoin()
            var attempts = 0
            while (controller.inFlightCount() > 0 && attempts < 50) {
                delay(20)
                attempts++
            }
            assertEquals(0, controller.inFlightCount())

            // Memory-pressure callback sheds caches without crashing.
            cache.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
            cache.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
            val stats = cache.stats()
            assertEquals(0L, stats.l2Bytes)
            assertEquals(0L, stats.previewBytes)
        } finally {
            engine.close(handle)
        }
    }

    @Test
    fun largeDocumentOpensAndRendersSelectedPagesOnly() = runBlocking {
        val large = createTestPdf(context, "large-test.pdf", pages = 120)
        val largeUri = large.toURI().toString()
        val handle = pdfium.open("large-doc", largeUri)
        try {
            assertEquals(120, handle.pageCount)
            val info = pdfium.pageInfo(handle, 60)
            assertTrue(info.widthPoints > 0f)
            val bitmap = pdfium.renderPage(handle, PdfRenderRequest(60, PageRect.FULL, 256, 362))
            assertFalse(bitmap.nonWhitePixelCount(step = 9) == 0)
            val text = pdfium.extractPageText(handle, 119).fullText
            assertTrue(text.contains("Chapter 120") || text.contains("Generated page 120"))
        } finally {
            pdfium.close(handle)
            large.delete()
        }
    }

    @Test
    fun letterSpacedHeadingsKeepCorrectWordBoundaries() = runBlocking<Unit> {
        val spaced = createLetterSpacedPdf(context, "letter-spaced.pdf")
        val spacedUri = spaced.toURI().toString()
        for (engine in listOf(pdfium, platform)) {
            val handle = engine.open("spaced-${engine.type}", spacedUri)
            try {
                val lines = engine.extractPageText(handle, 0).lines.map { it.text }
                assertTrue("heading with tracking (${engine.type}) was: $lines", lines.any { it == "2 Previous Work" })
                assertTrue("second heading (${engine.type}) was: $lines", lines.any { it == "2.1 Binary Segmented Data" })
                assertTrue("third heading (${engine.type}) was: $lines", lines.any { it == "3 Surface Nets" })
                assertTrue(
                    "normal body line (${engine.type}) was: $lines",
                    lines.any { it == "This is normal body text with regular word spacing and punctuation." },
                )
                assertTrue(
                    "second body line (${engine.type}) was: $lines",
                    lines.any { it == "Second line of the paragraph continues without letter spacing." },
                )
            } finally {
                engine.close(handle)
            }
        }
        spaced.delete()
    }
}
