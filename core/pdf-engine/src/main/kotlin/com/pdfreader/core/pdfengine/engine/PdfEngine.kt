package com.pdfreader.core.pdfengine.engine

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import com.pdfreader.core.common.model.ExtractedPageText
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PdfMetadata
import com.pdfreader.core.common.model.PdfPageInfo
import com.pdfreader.core.common.model.TocEntry
import java.io.File

enum class PdfEngineType { PDFIUM, PLATFORM }

/** An open PDF document. Native resources are owned by the engine that produced the handle. */
data class PdfHandle(
    val documentId: String,
    val uri: String,
    val engineType: PdfEngineType,
    val pageCount: Int,
    val metadata: PdfMetadata = PdfMetadata(),
)

/**
 * A region render request. [region] is in normalised page coordinates (0..1); [targetWidth]
 * and [targetHeight] are the pixel dimensions of the output bitmap. For a full-page render
 * [region] is [PageRect.FULL]. For a tile, the region is the tile rectangle and the target
 * size is the tile size at the chosen resolution level.
 */
data class PdfRenderRequest(
    val pageIndex: Int,
    val region: PageRect = PageRect.FULL,
    val targetWidth: Int,
    val targetHeight: Int,
    val renderAnnotations: Boolean = false,
)

/**
 * The single abstraction through which the application renders PDF pages and extracts text
 * and outlines. Both PDFium and Android's PdfRenderer are implemented behind it.
 */
interface PdfEngine {
    val type: PdfEngineType
    suspend fun open(documentId: String, uri: String): PdfHandle
    fun pageCount(handle: PdfHandle): Int
    suspend fun pageInfo(handle: PdfHandle, pageIndex: Int): PdfPageInfo
    suspend fun renderPage(handle: PdfHandle, request: PdfRenderRequest): Bitmap
    suspend fun extractPageText(handle: PdfHandle, pageIndex: Int): ExtractedPageText
    suspend fun outline(handle: PdfHandle): List<TocEntry>
    fun metadata(handle: PdfHandle): PdfMetadata
    suspend fun close(handle: PdfHandle)
}

open class PdfEngineException(message: String, cause: Throwable? = null) : Exception(message, cause)
class PdfOpenException(message: String, cause: Throwable? = null) : PdfEngineException(message, cause)
class PdfPasswordProtectedException(
    message: String = "This PDF is password protected and cannot be opened.",
    cause: Throwable? = null,
) : PdfEngineException(message, cause)
class PdfRenderException(message: String, cause: Throwable? = null) : PdfEngineException(message, cause)
class PdfTextExtractionException(message: String, cause: Throwable? = null) : PdfEngineException(message, cause)
class PdfDocumentClosedException(message: String = "Document is not open") : PdfEngineException(message)

/**
 * File access port used by the engines. Implemented by the filesystem module using the
 * Storage Access Framework; tests can provide a simple implementation over local files.
 */
interface PdfFileProvider {
    /** Opens a new read-only descriptor positioned at the start. The caller owns and closes it. */
    fun openDescriptor(uri: String): ParcelFileDescriptor

    /**
     * Returns a seekable local file with the document bytes. For content URIs the file is a
     * validated, bounded cache copy; for local files the original file is returned.
     */
    fun localFile(uri: String, cacheKey: String): File?

    fun isAccessible(uri: String): Boolean
}
