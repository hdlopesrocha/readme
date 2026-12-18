package com.pdfreader.core.pdfengine.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.pdfreader.core.common.metrics.PerformanceMetrics
import com.pdfreader.core.common.model.ExtractedPageText
import com.pdfreader.core.common.model.PdfMetadata
import com.pdfreader.core.common.model.PdfPageInfo
import com.pdfreader.core.common.model.TocEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil

/**
 * Rendering through the platform android.graphics.pdf.PdfRenderer.
 *
 * The platform renderer allows only one open page per document at a time and is not
 * thread-safe, so every operation is serialised by a per-document mutex. Region rendering is
 * achieved with a scale/translate matrix mapping the full page at the tile resolution into
 * the bitmap and clipping to the tile destination.
 */
@Singleton
class PlatformPdfRendererEngine @Inject constructor(
    private val fileProvider: PdfFileProvider,
    private val textExtractor: PdfBoxTextExtractor,
) : PdfEngine {

    override val type: PdfEngineType = PdfEngineType.PLATFORM

    private class OpenDoc(
        val handle: PdfHandle,
        val renderer: PdfRenderer,
        val pfd: ParcelFileDescriptor,
        val mutex: Mutex,
        val pageInfoCache: ConcurrentHashMap<Int, PdfPageInfo> = ConcurrentHashMap(),
    ) {
        var closed: Boolean = false
    }

    private val docs = ConcurrentHashMap<String, OpenDoc>()
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    override suspend fun open(documentId: String, uri: String): PdfHandle = withContext(dispatcher) {
        val pfd = try {
            fileProvider.openDescriptor(uri)
        } catch (e: Throwable) {
            throw PdfOpenException("Cannot open document: ${e.message}", e)
        }
        try {
            val renderer = try {
                PdfRenderer(pfd)
            } catch (e: SecurityException) {
                throw PdfPasswordProtectedException(cause = e)
            } catch (e: Throwable) {
                throw PdfOpenException("The platform PDF renderer could not open the document: ${e.message}", e)
            }
            val count = try {
                renderer.pageCount
            } catch (e: Throwable) {
                runCatching { renderer.close() }
                throw PdfOpenException("Could not read the page count", e)
            }
            if (count <= 0) {
                runCatching { renderer.close() }
                throw PdfOpenException("The document has no pages")
            }
            val handle = PdfHandle(documentId, uri, PdfEngineType.PLATFORM, count, PdfMetadata())
            docs[documentId] = OpenDoc(handle, renderer, pfd, Mutex())
            handle
        } catch (e: Throwable) {
            if (docs[documentId] == null) runCatching { pfd.close() }
            when (e) {
                is PdfEngineException -> throw e
                is CancellationException -> throw e
                else -> throw PdfOpenException("Failed to open PDF: ${e.message}", e)
            }
        }
    }

    override fun pageCount(handle: PdfHandle): Int = handle.pageCount

    override suspend fun pageInfo(handle: PdfHandle, pageIndex: Int): PdfPageInfo = withContext(dispatcher) {
        val od = openDoc(handle)
        od.pageInfoCache[pageIndex]?.let { return@withContext it }
        od.mutex.withLock {
            od.pageInfoCache[pageIndex]?.let { return@withLock it }
            val page = try {
                od.renderer.openPage(pageIndex)
            } catch (e: Throwable) {
                throw PdfRenderException("Cannot open page $pageIndex", e)
            }
            try {
                val info = PdfPageInfo(pageIndex, page.width.toFloat(), page.height.toFloat(), 0)
                if (info.widthPoints <= 0f || info.heightPoints <= 0f) {
                    throw PdfRenderException("Page $pageIndex has an invalid size")
                }
                od.pageInfoCache[pageIndex] = info
                info
            } catch (e: PdfRenderException) {
                throw e
            } catch (e: Throwable) {
                throw PdfRenderException("Cannot read page size", e)
            } finally {
                runCatching { page.close() }
            }
        }
    }

    override suspend fun renderPage(handle: PdfHandle, request: PdfRenderRequest): Bitmap = withContext(dispatcher) {
        val od = openDoc(handle)
        val width = request.targetWidth.coerceIn(1, MAX_BITMAP_DIM)
        val height = request.targetHeight.coerceIn(1, MAX_BITMAP_DIM)
        PerformanceMetrics.timed("pdf_render_platform_us") {
            od.mutex.withLock {
                if (request.pageIndex !in 0 until handle.pageCount) {
                    throw PdfRenderException("Page ${request.pageIndex} is outside the document")
                }
                val page = try {
                    od.renderer.openPage(request.pageIndex)
                } catch (e: Throwable) {
                    throw PdfRenderException("Cannot open page ${request.pageIndex}", e)
                }
                try {
                    val bitmap = try {
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    } catch (e: OutOfMemoryError) {
                        throw PdfRenderException("Not enough memory to allocate a ${width}x$height tile", e)
                    }
                    bitmap.eraseColor(Color.WHITE)
                    val region = request.region.clamp01()
                    val pageW = page.width.toFloat().coerceAtLeast(1f)
                    val pageH = page.height.toFloat().coerceAtLeast(1f)
                    val fullW = ceil(width / region.width.coerceAtLeast(0.0001f)).toFloat()
                    val fullH = ceil(height / region.height.coerceAtLeast(0.0001f)).toFloat()
                    val scaleX = fullW / pageW
                    val scaleY = fullH / pageH
                    val matrix = Matrix()
                    matrix.setScale(scaleX, scaleY)
                    matrix.postTranslate(-region.left * fullW, -region.top * fullH)
                    try {
                        page.render(
                            bitmap,
                            Rect(0, 0, width, height),
                            matrix,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                        )
                    } catch (e: Throwable) {
                        bitmap.recycle()
                        throw PdfRenderException("Platform renderer failed on page ${request.pageIndex}", e)
                    }
                    bitmap
                } finally {
                    runCatching { page.close() }
                }
            }
        }
    }

    override suspend fun extractPageText(handle: PdfHandle, pageIndex: Int): ExtractedPageText =
        textExtractor.extract(handle, pageIndex)

    override suspend fun outline(handle: PdfHandle): List<TocEntry> = textExtractor.outline(handle)

    override fun metadata(handle: PdfHandle): PdfMetadata = handle.metadata

    override suspend fun close(handle: PdfHandle) {
        val od = docs.remove(handle.documentId) ?: return
        withContext(dispatcher) {
            od.mutex.withLock {
                if (!od.closed) {
                    od.closed = true
                    runCatching { od.renderer.close() }
                    runCatching { od.pfd.close() }
                }
            }
            textExtractor.close(handle.documentId)
        }
    }

    private fun openDoc(handle: PdfHandle): OpenDoc {
        val od = docs[handle.documentId] ?: throw PdfDocumentClosedException()
        if (od.closed) throw PdfDocumentClosedException()
        return od
    }

    companion object {
        const val MAX_BITMAP_DIM = 4096
    }
}
