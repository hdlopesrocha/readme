package com.pdfreader.core.common.port

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.OcrPageResult
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.StructureResult
import com.pdfreader.core.common.model.TextBlock
import kotlinx.coroutines.flow.Flow

/**
 * Port for obtaining structured page text. Implemented by the document-structure feature
 * (which uses the PDF engine and, when needed, the OCR provider).
 */
interface DocumentTextProvider {
    /**
     * Returns ordered text blocks of a page, extracting (and if necessary OCR-ing) the page
     * on demand. Never blocks the caller's thread; the work is scheduled through the
     * processing coordinator with [priority].
     */
    suspend fun ensurePageText(
        documentId: String,
        pageIndex: Int,
        priority: Priority = Priority.P2,
        allowOcr: Boolean = true,
    ): List<TextBlock>

    /**
     * Ensures the document structure (sections, headings, search index) is built for the
     * current document version. [onProgress] receives (pagesDone, totalPages).
     */
    suspend fun ensureStructure(
        documentId: String,
        priority: Priority = Priority.P4,
        allowOcr: Boolean = false,
        onProgress: ((Int, Int) -> Unit)? = null,
    ): StructureResult

    /** Returns the persisted structure if it exists, without building it. */
    suspend fun getStructure(documentId: String): StructureResult?

    /** Persisted sections; emits updates after structure extraction. */
    fun observeSections(documentId: String): Flow<List<DocumentSection>>

    /** True if page text is already persisted for the current document version. */
    suspend fun isPageTextCached(documentId: String, pageIndex: Int): Boolean

    /** True if the stored page text came from OCR. */
    suspend fun isPageOcr(documentId: String, pageIndex: Int): Boolean

    /** Total page count of the document, opening it once if the count is not yet known. */
    suspend fun pageCount(documentId: String): Int
}

/**
 * Port for OCR. Implemented by the OCR feature using ML Kit.
 */
interface OcrProvider {
    /**
     * Recognises text on a page, returning cached results when available for the current
     * document version. On failure returns [OcrPageResult] with succeeded = false and marks
     * the page as failed; it does not throw for recognition problems.
     */
    suspend fun recognizePage(documentId: String, pageIndex: Int, priority: Priority = Priority.P2): OcrPageResult

    /** Whether OCR is required for the page according to page metadata (text layer missing). */
    suspend fun isOcrRequired(documentId: String, pageIndex: Int): Boolean

    fun observeOcrState(documentId: String, pageIndex: Int): Flow<OcrState?>
}

/** Port for locating thumbnail files; implemented by the filesystem module. */
interface ThumbnailStore {
    fun pathFor(documentId: String): String
    fun exists(documentId: String): Boolean
    fun delete(documentId: String)
    fun clear(): Long
    fun totalBytes(): Long
}

/** Port for recording non-fatal diagnostics and errors that should be visible in the UI. */
interface AppLogger {
    fun d(tag: String, message: String)
    fun w(tag: String, message: String, throwable: Throwable? = null)
    fun e(tag: String, message: String, throwable: Throwable? = null)
}

/**
 * Port for scheduling deferrable background jobs. Implemented in the app module with
 * WorkManager; features request work without depending on WorkManager or on each other.
 */
interface BackgroundWorkScheduler {
    /** Generates missing thumbnails (P5). */
    fun scheduleThumbnails()
    /** Builds structure and search indexes for documents that are not indexed yet (P4/P2). */
    fun scheduleIndexing(expeditedDocumentId: String? = null)
    /** OCR of remaining pages of a document (P2/P4). */
    fun scheduleOcr(documentId: String)
    /** Removes stale temporary caches. */
    fun scheduleCacheCleanup()
}

/** Typed error codes surfaced to the UI layer. */
enum class ErrorKind {
    PERMISSION_REVOKED,
    FILE_NOT_FOUND,
    FILE_INACCESSIBLE,
    DOCUMENT_CORRUPT,
    PASSWORD_PROTECTED,
    RENDER_FAILED,
    TEXT_UNAVAILABLE,
    OCR_FAILED,
    VOICE_UNAVAILABLE,
    TTS_ENGINE_UNAVAILABLE,
    SYNTHESIS_FAILED,
    PLAYBACK_FAILED,
    QUEUE_OVERFLOW,
    UNKNOWN,
}

class AppException(val kind: ErrorKind, message: String, cause: Throwable? = null) : Exception(message, cause)

/** Convenience: whether a block type should be skipped by the TTS reader. */
fun BlockType.isSpeakable(): Boolean = this != BlockType.HEADER && this != BlockType.FOOTER && this != BlockType.UNKNOWN
