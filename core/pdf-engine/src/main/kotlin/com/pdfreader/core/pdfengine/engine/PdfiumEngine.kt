package com.pdfreader.core.pdfengine.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import com.pdfreader.core.common.metrics.PerformanceMetrics
import com.pdfreader.core.common.model.ExtractedPageText
import com.pdfreader.core.common.model.PdfMetadata
import com.pdfreader.core.common.model.PdfPageInfo
import com.pdfreader.core.common.model.TocEntry
import com.shockwave.pdfium.PdfDocument
import com.shockwave.pdfium.PdfiumCore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * PDF rendering through PDFium (com.github.mhiew:pdfium-android 1.9.2).
 *
 * PDFium renders a page region directly: the page is laid out at the full-page pixel size
 * implied by the requested tile and shifted by a negative origin, so only the requested
 * region is rasterised into the target bitmap. All native calls are serialised per document.
 */
@Singleton
class PdfiumEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileProvider: PdfFileProvider,
    private val textExtractor: PdfBoxTextExtractor,
) : PdfEngine {

    override val type: PdfEngineType = PdfEngineType.PDFIUM

    private class OpenDoc(
        val handle: PdfHandle,
        val core: PdfiumCore,
        val doc: PdfDocument,
        val mutex: Mutex,
        val pageInfoCache: ConcurrentHashMap<Int, PdfPageInfo> = ConcurrentHashMap(),
    ) {
        var closed: Boolean = false
    }

    private val docs = ConcurrentHashMap<String, OpenDoc>()
    private val renderDispatcher = Dispatchers.IO.limitedParallelism(2)
    private val textDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val core: PdfiumCore by lazy { PdfiumCore(context.applicationContext) }

    override suspend fun open(documentId: String, uri: String): PdfHandle = withContext(renderDispatcher) {
        val pfd: ParcelFileDescriptor = try {
            fileProvider.openDescriptor(uri)
        } catch (e: Throwable) {
            throw PdfOpenException("Cannot open document: ${e.message}", e)
        }
        var openedDoc: PdfDocument? = null
        try {
            val pdfium = try {
                core
            } catch (t: Throwable) {
                throw PdfOpenException("PDFium native library is not available on this device", t)
            }
            val doc = try {
                pdfium.newDocument(pfd)
            } catch (e: Throwable) {
                if (e.javaClass.simpleName.contains("Password", ignoreCase = true)) {
                    throw PdfPasswordProtectedException(cause = e)
                }
                throw PdfOpenException("PDFium could not open the document: ${e.message}", e)
            }
            openedDoc = doc
            val count = try {
                pdfium.getPageCount(doc)
            } catch (e: Throwable) {
                throw PdfOpenException("PDFium could not read the page count", e)
            }
            if (count <= 0) throw PdfOpenException("The document has no pages")
            val meta = runCatching { pdfium.getDocumentMeta(doc) }.getOrNull()
            val metadata = PdfMetadata(
                title = meta?.title?.trim()?.takeIf { it.isNotEmpty() },
                author = meta?.author?.trim()?.takeIf { it.isNotEmpty() },
                subject = meta?.subject?.trim()?.takeIf { it.isNotEmpty() },
                producer = meta?.producer?.trim()?.takeIf { it.isNotEmpty() },
            )
            val handle = PdfHandle(documentId, uri, PdfEngineType.PDFIUM, count, metadata)
            docs[documentId] = OpenDoc(handle, pdfium, doc, Mutex())
            handle
        } catch (e: Throwable) {
            if (openedDoc != null) {
                runCatching { core.closeDocument(openedDoc) }
            } else {
                runCatching { pfd.close() }
            }
            when (e) {
                is PdfEngineException -> throw e
                is CancellationException -> throw e
                else -> throw PdfOpenException("Failed to open PDF with PDFium: ${e.message}", e)
            }
        }
    }

    override fun pageCount(handle: PdfHandle): Int = handle.pageCount

    override suspend fun pageInfo(handle: PdfHandle, pageIndex: Int): PdfPageInfo = withContext(renderDispatcher) {
        val od = openDoc(handle)
        od.pageInfoCache[pageIndex]?.let { return@withContext it }
        od.mutex.withLock {
            od.pageInfoCache[pageIndex]?.let { return@withLock it }
            ensurePageOpen(od, pageIndex)
            val w = try {
                od.core.getPageWidthPoint(od.doc, pageIndex).toFloat()
            } catch (e: Throwable) {
                throw PdfRenderException("Cannot read page size", e)
            }
            val h = try {
                od.core.getPageHeightPoint(od.doc, pageIndex).toFloat()
            } catch (e: Throwable) {
                throw PdfRenderException("Cannot read page size", e)
            }
            if (w <= 0f || h <= 0f) throw PdfRenderException("Page $pageIndex has an invalid size")
            PdfPageInfo(pageIndex, w, h, 0).also { od.pageInfoCache[pageIndex] = it }
        }
    }

    override suspend fun renderPage(handle: PdfHandle, request: PdfRenderRequest): Bitmap = withContext(renderDispatcher) {
        val od = openDoc(handle)
        val width = request.targetWidth.coerceIn(1, MAX_BITMAP_DIM)
        val height = request.targetHeight.coerceIn(1, MAX_BITMAP_DIM)
        PerformanceMetrics.timed("pdf_render_pdfium_us") {
            od.mutex.withLock {
                if (request.pageIndex !in 0 until handle.pageCount) {
                    throw PdfRenderException("Page ${request.pageIndex} is outside the document")
                }
                ensurePageOpen(od, request.pageIndex)
                val bitmap = try {
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                } catch (e: OutOfMemoryError) {
                    throw PdfRenderException("Not enough memory to allocate a ${width}x$height tile", e)
                }
                bitmap.eraseColor(Color.WHITE)
                val region = request.region.clamp01()
                val fullW = ceil(width / region.width.coerceAtLeast(0.0001f)).toInt().coerceIn(width, MAX_FULL_RENDER_DIM)
                val fullH = ceil(height / region.height.coerceAtLeast(0.0001f)).toInt().coerceIn(height, MAX_FULL_RENDER_DIM)
                val startX = -(region.left * fullW).roundToInt()
                val startY = -(region.top * fullH).roundToInt()
                try {
                    od.core.renderPageBitmap(
                        od.doc,
                        bitmap,
                        request.pageIndex,
                        startX,
                        startY,
                        fullW,
                        fullH,
                        request.renderAnnotations,
                    )
                } catch (e: Throwable) {
                    bitmap.recycle()
                    throw PdfRenderException("PDFium failed to render page ${request.pageIndex}", e)
                }
                bitmap
            }
        }
    }

    override suspend fun extractPageText(handle: PdfHandle, pageIndex: Int): ExtractedPageText =
        withContext(textDispatcher) {
            textExtractor.extract(handle, pageIndex)
        }

    override suspend fun outline(handle: PdfHandle): List<TocEntry> = withContext(textDispatcher) {
        val fromPdfium = runCatching {
            val od = openDoc(handle)
            od.mutex.withLock {
                val bookmarks = od.core.getTableOfContents(od.doc)
                val out = ArrayList<TocEntry>()
                fun walk(items: List<PdfDocument.Bookmark>?, level: Int) {
                    if (items == null || out.size >= MAX_OUTLINE_ENTRIES) return
                    for (b in items) {
                        if (out.size >= MAX_OUTLINE_ENTRIES) return
                        val title = b.getTitle()?.replace(WHITESPACE, " ")?.trim().orEmpty()
                        val page = b.getPageIdx().toInt()
                        if (title.isNotEmpty() && page in 0 until handle.pageCount) {
                            out.add(TocEntry(title, level.coerceAtMost(6), page))
                        }
                        if (b.hasChildren()) walk(b.getChildren(), level + 1)
                    }
                }
                walk(bookmarks, 1)
                out
            }
        }.getOrElse { emptyList() }
        if (fromPdfium.isNotEmpty()) fromPdfium else textExtractor.outline(handle)
    }

    override fun metadata(handle: PdfHandle): PdfMetadata = handle.metadata

    override suspend fun close(handle: PdfHandle) {
        val od = docs.remove(handle.documentId) ?: return
        withContext(textDispatcher) {
            od.mutex.withLock {
                if (!od.closed) {
                    od.closed = true
                    runCatching { od.core.closeDocument(od.doc) }
                }
            }
            textExtractor.close(handle.documentId)
        }
    }

    /** Opens a page handle in PDFium lazily, once per open document. Caller must hold the mutex. */
    private fun ensurePageOpen(od: OpenDoc, pageIndex: Int) {
        if (od.doc.hasPage(pageIndex)) return
        try {
            od.core.openPage(od.doc, pageIndex)
        } catch (e: Throwable) {
            throw PdfRenderException("PDFium could not load page $pageIndex", e)
        }
        if (!od.doc.hasPage(pageIndex)) {
            throw PdfRenderException("PDFium did not open page $pageIndex")
        }
    }

    private fun openDoc(handle: PdfHandle): OpenDoc {
        val od = docs[handle.documentId] ?: throw PdfDocumentClosedException()
        if (od.closed) throw PdfDocumentClosedException()
        return od
    }

    companion object {
        const val MAX_BITMAP_DIM = 4096
        const val MAX_FULL_RENDER_DIM = 8192
        private const val MAX_OUTLINE_ENTRIES = 2000
        private val WHITESPACE = Regex("\\s+")
    }
}
