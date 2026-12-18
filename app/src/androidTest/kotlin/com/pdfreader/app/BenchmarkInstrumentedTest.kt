package com.pdfreader.app

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Debug
import android.util.Log
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.SearchRequest
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.text.SearchEntries
import com.pdfreader.core.database.PdfReaderDatabase
import com.pdfreader.core.database.RoomDocumentContentRepository
import com.pdfreader.core.database.RoomDocumentRepository
import com.pdfreader.core.database.RoomSearchRepository
import com.pdfreader.core.database.FtsIndex
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.pdfreader.core.pdfengine.engine.PdfBoxTextExtractor
import com.pdfreader.core.pdfengine.engine.PdfRenderRequest
import com.pdfreader.core.pdfengine.engine.PdfiumEngine
import com.pdfreader.core.pdfengine.engine.PlatformPdfRendererEngine
import com.pdfreader.core.pdfengine.tiles.TileGrid
import com.pdfreader.core.pdfengine.tiles.TileLevel
import com.pdfreader.feature.documentstructure.analysis.PageLines
import com.pdfreader.feature.documentstructure.analysis.StructureAccumulator
import com.pdfreader.feature.documentstructure.analysis.TextStructureAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * Measures real timings on the device/emulator in use and writes them to
 * Android/data/com.pdfreader.app/files/benchmark_results.txt. No values are synthesised.
 */
@RunWith(AndroidJUnit4::class)
class BenchmarkInstrumentedTest {

    private fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000L
    private fun avg(values: List<Long>): String = String.format(Locale.US, "%.2f", values.average())

    @Test
    fun runBenchmarks() = runBlocking<Unit> {
        val context: Context = ApplicationProvider.getApplicationContext()
        val provider = TestFileProvider()
        val extractor = PdfBoxTextExtractor(context, provider)
        val pdfium = PdfiumEngine(context, provider, extractor)
        val platform = PlatformPdfRendererEngine(provider, extractor)
        val out = LinkedHashMap<String, String>()
        fun put(key: String, value: String) {
            out[key] = value
            Log.i("PdfReaderBench", "$key=$value")
        }

        put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
        put("android_api", Build.VERSION.SDK_INT.toString())
        put("abis", Build.SUPPORTED_ABIS.joinToString(","))
        put("fingerprint", Build.FINGERPRINT)

        var t0 = System.nanoTime()
        val big = createTestPdf(context, "bench-100.pdf", pages = 100, linesPerPage = 14)
        put("generate_100_page_pdf_ms", elapsedMs(t0).toString())
        val uri = big.toURI().toString()

        // ---- Document open
        for ((name, engine) in listOf("pdfium" to pdfium, "platform" to platform)) {
            val times = ArrayList<Long>()
            repeat(3) { i ->
                t0 = System.nanoTime()
                val h = engine.open("open-$name-$i", uri)
                times.add(elapsedMs(t0))
                engine.close(h)
            }
            put("open_100_pages_${name}_ms_avg", avg(times))
            put("open_100_pages_${name}_ms_min", times.min().toString())
        }

        val hPdfium = pdfium.open("bench-pdfium", uri)
        val hPlatform = platform.open("bench-platform", uri)
        val info = pdfium.pageInfo(hPdfium, 60)

        // ---- Full page render (1024 px wide)
        for ((name, engineAndHandle) in listOf("pdfium" to (pdfium to hPdfium), "platform" to (platform to hPlatform))) {
            val (engine, handle) = engineAndHandle
            val times = ArrayList<Long>()
            var sink: Bitmap? = null
            repeat(8) { i ->
                t0 = System.nanoTime()
                sink = engine.renderPage(handle, PdfRenderRequest(60 + i, PageRect.FULL, 1024, 1449))
                times.add(elapsedMs(t0))
            }
            put("full_page_render_1024_${name}_ms_avg", avg(times))
            put("full_page_render_1024_${name}_ms_min", times.min().toString())
            sink?.recycle()
        }

        // ---- Tile render (512 px tiles at LEVEL_1024)
        val tiles = TileGrid.tiles("bench", 60, info.aspectRatio, TileLevel.LEVEL_1024)
        run {
            val times = ArrayList<Long>()
            for (tile in tiles) {
                t0 = System.nanoTime()
                val bmp = pdfium.renderPage(hPdfium, tile.renderRequest())
                times.add(elapsedMs(t0))
                bmp.recycle()
            }
            put("tile_render_pdfium_tiles_per_a4_page_level_1024", tiles.size.toString())
            put("tile_render_pdfium_512px_ms_avg", avg(times))
            put("tile_render_pdfium_page_total_ms", times.sum().toString())
        }

        // ---- Text extraction (PDFBox) per page
        run {
            val times = ArrayList<Long>()
            for (p in 0 until 10) {
                t0 = System.nanoTime()
                extractor.extract(hPdfium, p)
                times.add(elapsedMs(t0))
            }
            put("text_extraction_pdfbox_ms_per_page_avg", avg(times))
            put("text_extraction_pdfbox_ms_per_page_min", times.min().toString())
        }

        // ---- Open + first tile (time to first visible tile at phone width 1080 px)
        pdfium.close(hPdfium)
        platform.close(hPlatform)
        run {
            t0 = System.nanoTime()
            val h = pdfium.open("first-tile", uri)
            val inf = pdfium.pageInfo(h, 0)
            val first = TileGrid.tiles("first-tile", 0, inf.aspectRatio, TileLevel.forDisplayWidth(1080)).first()
            val bmp = pdfium.renderPage(h, first.renderRequest())
            put("time_to_first_tile_1080px_ms", elapsedMs(t0).toString())
            bmp.recycle()
            pdfium.close(h)
        }

        // ---- Structure analysis (pure Kotlin) over 30 extracted pages
        val hStruct = pdfium.open("bench-structure", uri)
        run {
            val analyzer = TextStructureAnalyzer()
            val pageLines = ArrayList<PageLines>()
            for (p in 0 until 30) {
                val e = extractor.extract(hStruct, p)
                pageLines.add(PageLines(p, e.widthPoints, e.heightPoints, e.lines))
            }
            val profile = analyzer.buildProfile(pageLines.take(16))
            t0 = System.nanoTime()
            val acc = StructureAccumulator()
            for (pl in pageLines) acc.addPage(analyzer.analyzePage(pl, profile))
            val result = acc.finalize(30)
            val total = elapsedMs(t0)
            put("structure_analysis_30_pages_ms_total", total.toString())
            put("structure_analysis_ms_per_page", String.format(Locale.US, "%.2f", total / 30.0))
            put("structure_analysis_sections_detected", result.sections.size.toString())
        }
        pdfium.close(hStruct)

        // ---- FTS5 indexing and search on a 400-block in-memory database
        run {
            val db = Room.inMemoryDatabaseBuilder(context, PdfReaderDatabase::class.java)
                .setDriver(BundledSQLiteDriver())
                .allowMainThreadQueries()
                .build()
            val ftsIndex = FtsIndex(db)
            val docRepo = RoomDocumentRepository(db)
            val contentRepo = RoomDocumentContentRepository(db, ftsIndex)
            val searchRepo = RoomSearchRepository(db, ftsIndex)
            docRepo.upsertDocuments(listOf(Document("bench", "content://bench", "bench.pdf", 1, 1, null, "bench.pdf", pageCount = 20)))
            val vocab = "incremental speech synthesis reading document chapter section portuguese english text audio playback search annotation bookmark structure extraction rendering ocr offline".split(" ")
            t0 = System.nanoTime()
            var entries = 0
            for (p in 0 until 20) {
                val blocks = (0 until 20).map { b ->
                    val words = (0 until 14).map { w -> vocab[(p * 7 + b * 3 + w * 5) % vocab.size] }
                    TextBlock("bench:p$p:b$b", "bench", p, b, words.joinToString(" "), BlockType.PARAGRAPH, PageRect(0.1f, 0.05f + b * 0.04f, 0.9f, 0.08f + b * 0.04f))
                }
                contentRepo.replacePageText(PageRecord(documentId = "bench", pageIndex = p, widthPoints = 595f, heightPoints = 842f, rotation = 0, hasTextLayer = true, charCount = 500, textExtractedAt = 1L), blocks, SearchEntries.forBlocks("bench", p, blocks))
                entries += blocks.size
            }
            put("fts5_available", searchRepo.isFtsAvailable().toString())
            put("fts_index_${entries}_blocks_ms", elapsedMs(t0).toString())
            val terms = listOf("incremental", "speech synthesis", "portuguese", "offline search", "rendering", "annotation bookmark", "ocr text", "structure")
            val times = ArrayList<Long>()
            var totalHits = 0
            repeat(3) {
                for (term in terms) {
                    t0 = System.nanoTime()
                    totalHits += searchRepo.search(SearchRequest(term, limit = 50)).size
                    times.add(elapsedMs(t0))
                }
            }
            put("fts_search_ms_avg", avg(times))
            put("fts_search_ms_max", times.max().toString())
            put("fts_search_sample_total_hits_24_queries", totalHits.toString())
            db.close()
        }

        // ---- OCR with bundled ML Kit model on a 1600 px rendered page
        run {
            val hOcr = platform.open("bench-ocr", uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val bmp = platform.renderPage(hOcr, PdfRenderRequest(0, PageRect.FULL, 1131, 1600))
            t0 = System.nanoTime()
            val text = Tasks.await(recognizer.process(InputImage.fromBitmap(bmp, 0)))
            put("ocr_mlkit_first_page_ms_including_model_init", elapsedMs(t0).toString())
            put("ocr_mlkit_first_page_blocks", text.textBlocks.size.toString())
            val bmp2 = platform.renderPage(hOcr, PdfRenderRequest(1, PageRect.FULL, 1131, 1600))
            t0 = System.nanoTime()
            Tasks.await(recognizer.process(InputImage.fromBitmap(bmp2, 0)))
            put("ocr_mlkit_second_page_ms", elapsedMs(t0).toString())
            recognizer.close()
            platform.close(hOcr)
        }

        // ---- Memory
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        put("heap_class_mb", am.memoryClass.toString())
        val runtime = Runtime.getRuntime()
        put("java_heap_used_mb_after_benchmarks", String.format(Locale.US, "%.1f", (runtime.totalMemory() - runtime.freeMemory()) / (1024.0 * 1024.0)))
        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        put("pss_mb_after_benchmarks", String.format(Locale.US, "%.1f", memInfo.totalPss / 1024.0))
        put("timestamp_utc", java.util.Date().toString())

        val file = File(context.getExternalFilesDir(null) ?: context.filesDir, "benchmark_results.txt")
        file.writeText(out.entries.joinToString("\n") { "${it.key}=${it.value}" })
        Log.i("PdfReaderBench", "results written to ${file.absolutePath}")
        big.delete()
    }
}
