package com.pdfreader.feature.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.pdfreader.core.common.model.OcrPageResult
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.PdfPageInfo
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.model.ProcessingLane
import com.pdfreader.core.common.port.AppLogger
import com.pdfreader.core.common.port.OcrProvider
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.text.SearchEntries
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfRenderRequest
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * OCR using ML Kit Text Recognition v2 with the bundled Latin-script model (Portuguese and
 * English, fully offline). Results are persisted as regular OCR text blocks together with
 * their page record and search entries, so recognised text is immediately available to
 * structure analysis, search and TTS and is never recomputed for an unchanged document.
 */
@Singleton
class MlKitOcrProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: PdfEngine,
    private val sessionManager: PdfSessionManager,
    private val documentRepository: DocumentRepository,
    private val contentRepository: DocumentContentRepository,
    private val coordinator: ProcessingCoordinator,
    private val logger: AppLogger,
) : OcrProvider {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun isOcrRequired(documentId: String, pageIndex: Int): Boolean {
        val page = contentRepository.getPage(documentId, pageIndex)
        if (page != null) return page.ocrState == OcrState.REQUIRED
        return documentRepository.getDocument(documentId)?.textLayerAvailable == false
    }

    override fun observeOcrState(documentId: String, pageIndex: Int): Flow<OcrState?> = flow {
        emit(contentRepository.getPage(documentId, pageIndex)?.ocrState)
    }

    override suspend fun recognizePage(documentId: String, pageIndex: Int, priority: Priority): OcrPageResult {
        val doc = documentRepository.getDocument(documentId)
            ?: return failed(pageIndex, "Document not found")

        contentRepository.getPage(documentId, pageIndex)?.let { page ->
            if (page.ocrState == OcrState.DONE) {
                return OcrPageResult(
                    pageIndex = pageIndex,
                    blocks = contentRepository.getBlocksForPage(documentId, pageIndex),
                    averageConfidence = page.ocrConfidence,
                    succeeded = true,
                )
            }
        }

        return coordinator.run(priority, ProcessingLane.OCR) {
            // Re-check inside the single-permit OCR lane: another caller may have finished it.
            val again = contentRepository.getPage(documentId, pageIndex)
            if (again?.ocrState == OcrState.DONE) {
                return@run OcrPageResult(
                    pageIndex = pageIndex,
                    blocks = contentRepository.getBlocksForPage(documentId, pageIndex),
                    averageConfidence = again.ocrConfidence,
                    succeeded = true,
                )
            }
            try {
                val handle = sessionManager.acquire(doc.id, doc.uri)
                val info: PdfPageInfo
                val bitmap: Bitmap
                try {
                    info = engine.pageInfo(handle, pageIndex)
                    val aspect = (info.heightPoints / info.widthPoints).takeIf { it.isFinite() && it > 0f } ?: 1.414f
                    val width: Int
                    val height: Int
                    if (aspect >= 1f) {
                        height = OCR_LONG_EDGE_PX
                        width = (OCR_LONG_EDGE_PX / aspect).roundToInt().coerceAtLeast(64)
                    } else {
                        width = OCR_LONG_EDGE_PX
                        height = (OCR_LONG_EDGE_PX * aspect).roundToInt().coerceAtLeast(64)
                    }
                    bitmap = engine.renderPage(handle, PdfRenderRequest(pageIndex, PageRect.FULL, width, height))
                } finally {
                    sessionManager.release(handle)
                }

                val recognized: Text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                val paragraphs = mapParagraphs(recognized, bitmap.width.toFloat(), bitmap.height.toFloat())
                val blocks = OcrTextMapper.toBlocks(doc.id, pageIndex, paragraphs)
                val confidence = OcrTextMapper.averageConfidence(paragraphs)
                val now = System.currentTimeMillis()
                val alnum = blocks.sumOf { b -> b.text.count { it.isLetterOrDigit() } }
                val succeeded = blocks.isNotEmpty()
                val record = PageRecord(
                    documentId = doc.id,
                    pageIndex = pageIndex,
                    widthPoints = info.widthPoints,
                    heightPoints = info.heightPoints,
                    rotation = info.rotation,
                    hasTextLayer = false,
                    charCount = alnum,
                    textExtractedAt = now,
                    ocrState = if (succeeded) OcrState.DONE else OcrState.FAILED,
                    ocrConfidence = confidence,
                    ocrAt = now,
                )
                contentRepository.replacePageText(record, blocks, SearchEntries.forBlocks(doc.id, pageIndex, blocks))
                OcrPageResult(
                    pageIndex = pageIndex,
                    blocks = blocks,
                    lines = OcrTextMapper.linesOf(paragraphs),
                    averageConfidence = confidence,
                    succeeded = succeeded,
                    errorMessage = if (succeeded) null else "No readable text was recognised on this page",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.w(TAG, "OCR failed for $documentId page $pageIndex: ${e.message}", e)
                persistFailure(doc.id, pageIndex, e.message ?: "OCR failed")
            }
        }
    }

    private suspend fun persistFailure(documentId: String, pageIndex: Int, message: String): OcrPageResult {
        val now = System.currentTimeMillis()
        val existing = contentRepository.getPage(documentId, pageIndex)
        if (existing != null) {
            contentRepository.updatePageOcrState(documentId, pageIndex, OcrState.FAILED, null, now)
        } else {
            contentRepository.upsertPage(
                PageRecord(
                    documentId = documentId,
                    pageIndex = pageIndex,
                    widthPoints = 0f,
                    heightPoints = 0f,
                    rotation = 0,
                    hasTextLayer = false,
                    charCount = 0,
                    textExtractedAt = now,
                    ocrState = OcrState.FAILED,
                    ocrAt = now,
                ),
            )
        }
        return OcrPageResult(
            pageIndex = pageIndex,
            blocks = emptyList(),
            succeeded = false,
            errorMessage = "Text recognition is unavailable for this page: $message",
        )
    }

    private fun mapParagraphs(text: Text, width: Float, height: Float): List<OcrParagraphInput> {
        val result = ArrayList<OcrParagraphInput>()
        for (block in text.textBlocks) {
            val lines = ArrayList<OcrLineInput>()
            for (line in block.lines) {
                val content = line.text
                if (content.isBlank()) continue
                val box = line.boundingBox ?: continue
                val bounds = PageRect.fromPixels(
                    box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat(), width, height,
                )
                if (bounds.isEmpty()) continue
                lines.add(OcrLineInput(content, bounds, lineConfidence(line)))
            }
            if (lines.isEmpty()) continue
            val bounds = block.boundingBox?.let {
                PageRect.fromPixels(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat(), width, height)
            } ?: lines.map { it.bounds }.reduce { a, b -> a.union(b) }
            result.add(OcrParagraphInput(lines, bounds))
        }
        return result
    }

    private fun lineConfidence(line: Text.Line): Float? = try {
        OcrTextMapper.normalizeConfidence(line.confidence)
    } catch (e: Throwable) {
        null
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { value -> if (cont.isActive) cont.resume(value) }
        addOnFailureListener { error -> if (cont.isActive) cont.resumeWithException(error) }
        addOnCanceledListener { if (cont.isActive) cont.cancel() }
    }

    private fun failed(pageIndex: Int, message: String): OcrPageResult =
        OcrPageResult(pageIndex, emptyList(), emptyList(), null, succeeded = false, errorMessage = message)

    companion object {
        private const val TAG = "MlKitOcrProvider"
        /** Long edge of the bitmap sent to ML Kit; clamped for memory safety. */
        const val OCR_LONG_EDGE_PX = 1600
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class OcrModule {
    @Binds
    @Singleton
    abstract fun bindOcrProvider(impl: MlKitOcrProvider): OcrProvider
}
