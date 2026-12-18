package com.pdfreader.app.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.port.BackgroundWorkScheduler
import com.pdfreader.core.common.port.DocumentTextProvider
import com.pdfreader.core.common.port.OcrProvider
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.filesystem.CacheManager
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import com.pdfreader.feature.library.data.ThumbnailGenerator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules persistent, deferrable background jobs with WorkManager. */
@Singleton
class WorkManagerScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : BackgroundWorkScheduler {

    private fun workManager(): WorkManager = WorkManager.getInstance(context)

    override fun scheduleThumbnails() {
        val request = OneTimeWorkRequestBuilder<ThumbnailWorker>()
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        workManager().enqueueUniqueWork(WORK_THUMBNAILS, ExistingWorkPolicy.KEEP, request)
    }

    override fun scheduleIndexing(expeditedDocumentId: String?) {
        val request = OneTimeWorkRequestBuilder<DocumentIndexingWorker>()
            .setInputData(workDataOf(KEY_DOCUMENT_ID to (expeditedDocumentId ?: "")))
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        val name = if (expeditedDocumentId != null) "indexing-$expeditedDocumentId" else WORK_INDEXING
        workManager().enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request)
    }

    override fun scheduleOcr(documentId: String) {
        val request = OneTimeWorkRequestBuilder<OcrWorker>()
            .setInputData(workDataOf(KEY_DOCUMENT_ID to documentId))
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        workManager().enqueueUniqueWork("ocr-$documentId", ExistingWorkPolicy.KEEP, request)
    }

    override fun scheduleCacheCleanup() {
        val request = OneTimeWorkRequestBuilder<CacheCleanupWorker>().build()
        workManager().enqueueUniqueWork(WORK_CACHE_CLEANUP, ExistingWorkPolicy.KEEP, request)
    }

    fun schedulePeriodicCacheCleanup() {
        val request = PeriodicWorkRequestBuilder<CacheCleanupWorker>(12, TimeUnit.HOURS).build()
        workManager().enqueueUniquePeriodicWork(WORK_CACHE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    companion object {
        const val KEY_DOCUMENT_ID = "documentId"
        private const val WORK_THUMBNAILS = "pdfreader-thumbnails"
        private const val WORK_INDEXING = "pdfreader-indexing"
        private const val WORK_CACHE_CLEANUP = "pdfreader-cache-cleanup"
        private const val WORK_CACHE_PERIODIC = "pdfreader-cache-cleanup-periodic"
    }
}

/** Generates missing thumbnails (P5). */
@HiltWorker
class ThumbnailWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val documentRepository: DocumentRepository,
    private val generator: ThumbnailGenerator,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val docs = runCatching { documentRepository.observeAllDocuments().first() }.getOrDefault(emptyList())
        var generated = 0
        for (doc in docs) {
            if (isStopped) break
            if (!doc.accessible) continue
            val existing = doc.thumbnailPath
            if (existing != null && java.io.File(existing).exists()) continue
            if (generator.ensureThumbnail(doc) != null) generated++
            if (generated >= MAX_PER_RUN) break
        }
        return Result.success()
    }

    companion object {
        private const val MAX_PER_RUN = 40
    }
}

/**
 * Builds document structure and search indexes for documents that are not indexed yet,
 * prioritising the most recently opened ones (P4). Pages without a text layer are flagged
 * for OCR and handed to [OcrWorker].
 */
@HiltWorker
class DocumentIndexingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val documentRepository: DocumentRepository,
    private val contentRepository: DocumentContentRepository,
    private val textProvider: DocumentTextProvider,
    private val scheduler: WorkManagerScheduler,
    private val sessionManager: PdfSessionManager,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val requestedId = inputData.getString(WorkManagerScheduler.KEY_DOCUMENT_ID)?.takeIf { it.isNotBlank() }
        val docs: List<Document> = if (requestedId != null) {
            listOfNotNull(documentRepository.getDocument(requestedId))
        } else {
            runCatching { documentRepository.observeAllDocuments().first() }.getOrDefault(emptyList())
                .filter { it.accessible && it.structureAt == null }
                .sortedByDescending { it.lastOpenedAt ?: it.addedAt }
        }
        if (docs.isEmpty()) return Result.success()
        for (doc in docs) {
            if (isStopped) break
            if (!doc.accessible || doc.structureAt != null) continue
            try {
                runCatching { documentRepository.updateIndexingState(doc.id, IndexingState.QUEUED) }
                textProvider.ensureStructure(doc.id, Priority.P4, allowOcr = false)
                // If the pass left scanned pages needing OCR, schedule background OCR for the document.
                val pages = runCatching { contentRepository.getPages(doc.id) }.getOrDefault(emptyList())
                if (pages.any { it.ocrState == OcrState.REQUIRED }) {
                    scheduler.scheduleOcr(doc.id)
                }
                // Free engine handles held for the background pass.
                runCatching { sessionManager.closeDocument(doc.id) }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                runCatching { documentRepository.updateIndexingState(doc.id, IndexingState.FAILED) }
            }
        }
        return Result.success()
    }
}

/**
 * OCR of remaining pages of a document that have a text layer requirement (P4). Processes
 * a bounded number of pages per run and re-enqueues itself while pages remain.
 */
@HiltWorker
class OcrWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val contentRepository: DocumentContentRepository,
    private val ocrProvider: OcrProvider,
    private val scheduler: WorkManagerScheduler,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val documentId = inputData.getString(WorkManagerScheduler.KEY_DOCUMENT_ID) ?: return Result.success()
        val pages = runCatching { contentRepository.getPages(documentId) }.getOrDefault(emptyList())
        val pending = pages.filter { it.ocrState == OcrState.REQUIRED && it.textExtractedAt != null }.map { it.pageIndex }
        if (pending.isEmpty()) return Result.success()
        var processed = 0
        for (page in pending) {
            if (isStopped) break
            ocrProvider.recognizePage(documentId, page, Priority.P4)
            processed++
            if (processed >= MAX_PAGES_PER_RUN) break
        }
        val remaining = runCatching { contentRepository.getPages(documentId) }.getOrDefault(emptyList())
            .any { it.ocrState == OcrState.REQUIRED && it.textExtractedAt != null }
        if (remaining && !isStopped) scheduler.scheduleOcr(documentId)
        return Result.success()
    }

    companion object {
        private const val MAX_PAGES_PER_RUN = 25
    }
}

/** Enforces temporary cache limits and deletes stale TTS audio sessions. Never touches user data. */
@HiltWorker
class CacheCleanupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val cacheManager: CacheManager,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        withContext(Dispatchers.IO) { runCatching { cacheManager.cleanupStale() } }
        return Result.success()
    }
}
