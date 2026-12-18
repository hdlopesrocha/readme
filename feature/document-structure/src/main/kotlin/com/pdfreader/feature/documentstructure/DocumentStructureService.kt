package com.pdfreader.feature.documentstructure

import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.ExtractedPageText
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.MIN_TEXT_LAYER_ALNUM_CHARS
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.model.ProcessingLane
import com.pdfreader.core.common.model.StructureResult
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.port.AppException
import com.pdfreader.core.common.port.DocumentTextProvider
import com.pdfreader.core.common.port.ErrorKind
import com.pdfreader.core.common.port.OcrProvider
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.text.SearchEntries
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfEngineException
import com.pdfreader.core.pdfengine.engine.PdfHandle
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import com.pdfreader.feature.documentstructure.analysis.AnalyzedBlock
import com.pdfreader.feature.documentstructure.analysis.DocumentStructureResult
import com.pdfreader.feature.documentstructure.analysis.PageAnalysis
import com.pdfreader.feature.documentstructure.analysis.PageLines
import com.pdfreader.feature.documentstructure.analysis.StructureAccumulator
import com.pdfreader.feature.documentstructure.analysis.TextStructureAnalyzer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Orchestrates page text extraction, OCR fallback and document-structure building, and
 * implements the [DocumentTextProvider] port consumed by the viewer, search and TTS.
 *
 * Pages are processed one at a time; blocks and search entries are persisted per page so
 * memory use depends on the number of headings, not on the number of pages. The structure
 * pass is cancellable between pages and leaves the document in a consistent retryable state
 * when cancelled.
 */
@Singleton
class DocumentStructureService @Inject constructor(
    private val engine: PdfEngine,
    private val sessionManager: PdfSessionManager,
    private val documentRepository: DocumentRepository,
    private val contentRepository: DocumentContentRepository,
    private val coordinator: ProcessingCoordinator,
    private val ocrProvider: Provider<OcrProvider>,
) : DocumentTextProvider {

    private val analyzer = TextStructureAnalyzer()
    private val structureMutex = Mutex()

    override suspend fun ensurePageText(
        documentId: String,
        pageIndex: Int,
        priority: Priority,
        allowOcr: Boolean,
    ): List<TextBlock> {
        val doc = documentRepository.getDocument(documentId)
            ?: throw AppException(ErrorKind.FILE_NOT_FOUND, "Document not found")
        val cached = contentRepository.getPage(documentId, pageIndex)
        if (cached?.textExtractedAt != null && !(allowOcr && cached.ocrState == OcrState.REQUIRED)) {
            return contentRepository.getBlocksForPage(documentId, pageIndex)
        }
        return coordinator.run(priority, ProcessingLane.TEXT) {
            val again = contentRepository.getPage(documentId, pageIndex)
            if (again?.textExtractedAt != null && !(allowOcr && again.ocrState == OcrState.REQUIRED)) {
                return@run contentRepository.getBlocksForPage(documentId, pageIndex)
            }
            extractAndPersistPage(doc, pageIndex, priority, allowOcr)
        }
    }

    override suspend fun ensureStructure(
        documentId: String,
        priority: Priority,
        allowOcr: Boolean,
        onProgress: ((Int, Int) -> Unit)?,
    ): StructureResult {
        val initial = documentRepository.getDocument(documentId)
            ?: throw AppException(ErrorKind.FILE_NOT_FOUND, "Document not found")
        if (initial.structureAt != null) {
            val sections = contentRepository.getSections(documentId)
            val pages = initial.pageCount ?: (sections.maxOfOrNull { it.endPage + 1 } ?: 0)
            return StructureResult(documentId, pages, sections)
        }
        return coordinator.run(priority, ProcessingLane.INDEX) {
            structureMutex.withLock {
                val doc = documentRepository.getDocument(documentId)
                    ?: throw AppException(ErrorKind.FILE_NOT_FOUND, "Document not found")
                if (doc.structureAt != null) {
                    val sections = contentRepository.getSections(documentId)
                    return@withLock StructureResult(documentId, doc.pageCount ?: sections.size, sections)
                }
                buildStructure(doc, priority, allowOcr, onProgress)
            }
        }
    }

    override suspend fun getStructure(documentId: String): StructureResult? {
        val doc = documentRepository.getDocument(documentId) ?: return null
        if (doc.structureAt == null) return null
        val sections = contentRepository.getSections(documentId)
        val pages = doc.pageCount ?: (sections.maxOfOrNull { it.endPage + 1 } ?: 0)
        return StructureResult(documentId, pages, sections)
    }

    override fun observeSections(documentId: String): Flow<List<DocumentSection>> =
        contentRepository.observeSections(documentId)

    override suspend fun isPageTextCached(documentId: String, pageIndex: Int): Boolean =
        contentRepository.getPage(documentId, pageIndex)?.textExtractedAt != null

    override suspend fun isPageOcr(documentId: String, pageIndex: Int): Boolean =
        contentRepository.getBlocksForPage(documentId, pageIndex).any { it.isOcr }

    override suspend fun pageCount(documentId: String): Int {
        val doc = documentRepository.getDocument(documentId)
            ?: throw AppException(ErrorKind.FILE_NOT_FOUND, "Document not found")
        doc.pageCount?.let { if (it > 0) return it }
        return try {
            sessionManager.withHandle(doc.id, doc.uri) { handle ->
                runCatching {
                    documentRepository.updatePdfInfo(
                        doc.id, handle.pageCount, doc.title ?: handle.metadata.title, doc.author ?: handle.metadata.author,
                    )
                }
                handle.pageCount
            }
        } catch (e: AppException) {
            throw e
        } catch (e: PdfEngineException) {
            throw AppException(ErrorKind.DOCUMENT_CORRUPT, "Could not open the document: ${e.message}", e)
        }
    }

    // ------------------------------------------------------------------ page extraction

    private suspend fun extractAndPersistPage(
        doc: Document,
        pageIndex: Int,
        priority: Priority,
        allowOcr: Boolean,
    ): List<TextBlock> {
        var info: Pair<Float, Float>? = null
        var metaPageCount: Int? = null
        var metaTitle: String? = null
        var metaAuthor: String? = null
        val extracted: ExtractedPageText? = try {
            sessionManager.withHandle(doc.id, doc.uri) { handle ->
                metaPageCount = handle.pageCount
                metaTitle = handle.metadata.title
                metaAuthor = handle.metadata.author
                val pageInfo = runCatching { engine.pageInfo(handle, pageIndex) }.getOrNull()
                if (pageInfo != null) info = pageInfo.widthPoints to pageInfo.heightPoints
                try {
                    engine.extractPageText(handle, pageIndex)
                } catch (e: PdfEngineException) {
                    null
                }
            }
        } catch (e: AppException) {
            throw e
        } catch (e: PdfEngineException) {
            null
        }

        // Update document-level PDF metadata once it is known.
        val count = metaPageCount
        if (count != null && (doc.pageCount != count || (doc.title == null && metaTitle != null))) {
            runCatching {
                documentRepository.updatePdfInfo(doc.id, count, doc.title ?: metaTitle, doc.author ?: metaAuthor)
            }
        }

        if (extracted != null && extracted.hasUsableText) {
            val pageLines = PageLines(pageIndex, extracted.widthPoints, extracted.heightPoints, extracted.lines)
            val profile = analyzer.buildProfile(listOf(pageLines))
            val analysis = analyzer.analyzePage(pageLines, profile)
            val blocks = analysis.blocks.map { it.toTextBlock(doc.id) }
            val record = PageRecord(
                documentId = doc.id,
                pageIndex = pageIndex,
                widthPoints = extracted.widthPoints,
                heightPoints = extracted.heightPoints,
                rotation = extracted.rotation,
                hasTextLayer = true,
                charCount = extracted.alnumCount,
                textExtractedAt = System.currentTimeMillis(),
                ocrState = OcrState.NOT_NEEDED,
            )
            contentRepository.replacePageText(record, blocks, SearchEntries.forBlocks(doc.id, pageIndex, blocks))
            return blocks
        }

        // No usable text layer: OCR when allowed, otherwise remember that OCR is required.
        if (allowOcr) {
            val result = runCatching { ocrProvider.get().recognizePage(doc.id, pageIndex, priority) }.getOrNull()
            if (result != null) {
                return if (result.succeeded) result.blocks else emptyList()
            }
            // OCR could not even be invoked: record a failed state so it is visible and retryable.
            val now = System.currentTimeMillis()
            val record = PageRecord(
                documentId = doc.id,
                pageIndex = pageIndex,
                widthPoints = info?.first ?: 0f,
                heightPoints = info?.second ?: 0f,
                rotation = 0,
                hasTextLayer = false,
                charCount = 0,
                textExtractedAt = now,
                ocrState = OcrState.FAILED,
                ocrAt = now,
            )
            contentRepository.replacePageText(record, emptyList(), emptyList())
            return emptyList()
        }

        val now = System.currentTimeMillis()
        val record = PageRecord(
            documentId = doc.id,
            pageIndex = pageIndex,
            widthPoints = extracted?.widthPoints ?: info?.first ?: 0f,
            heightPoints = extracted?.heightPoints ?: info?.second ?: 0f,
            rotation = extracted?.rotation ?: 0,
            hasTextLayer = false,
            charCount = extracted?.alnumCount ?: 0,
            textExtractedAt = now,
            ocrState = OcrState.REQUIRED,
        )
        contentRepository.replacePageText(record, emptyList(), emptyList())
        return emptyList()
    }

    // ------------------------------------------------------------------ structure pass

    private suspend fun buildStructure(
        doc: Document,
        priority: Priority,
        allowOcr: Boolean,
        onProgress: ((Int, Int) -> Unit)?,
    ): StructureResult {
        documentRepository.updateIndexingState(doc.id, IndexingState.RUNNING)
        var completed = false
        val handle = sessionManager.acquire(doc.id, doc.uri)
        try {
            val pageCount = handle.pageCount
            val outline = runCatching { engine.outline(handle) }.getOrDefault(emptyList())
            val now = System.currentTimeMillis()
            if (doc.pageCount != pageCount || (doc.title == null && handle.metadata.title != null)) {
                runCatching {
                    documentRepository.updatePdfInfo(
                        doc.id, pageCount, doc.title ?: handle.metadata.title, doc.author ?: handle.metadata.author,
                    )
                }
            }

            // 1. Stratified sample for body font statistics.
            val sampleIndices = samplePageIndices(pageCount, SAMPLE_PAGES)
            val geometryCache = HashMap<Int, ExtractedPageText>()
            val samplePages = ArrayList<PageLines>()
            for (idx in sampleIndices) {
                currentCoroutineContext().ensureActive()
                val text = extractNativeText(handle, idx) ?: continue
                geometryCache[idx] = text
                if (text.lines.isNotEmpty()) {
                    samplePages.add(PageLines(idx, text.widthPoints, text.heightPoints, text.lines))
                }
            }
            val profile = analyzer.buildProfile(samplePages)
            val accumulator = StructureAccumulator(outline)
            var anyTextLayer = false

            // 2. Streaming page pass.
            for (pageIndex in 0 until pageCount) {
                currentCoroutineContext().ensureActive()
                val native = geometryCache[pageIndex] ?: extractNativeText(handle, pageIndex)
                val lines = native?.lines.orEmpty()
                val alnum = lines.sumOf { l -> l.text.count { it.isLetterOrDigit() } }
                if (native != null && alnum >= MIN_TEXT_LAYER_ALNUM_CHARS) {
                    anyTextLayer = true
                    val pageLines = PageLines(pageIndex, native.widthPoints, native.heightPoints, lines)
                    val analysis = analyzer.analyzePage(pageLines, profile)
                    val blocks = analysis.blocks.map { it.toTextBlock(doc.id) }
                    val record = PageRecord(
                        documentId = doc.id,
                        pageIndex = pageIndex,
                        widthPoints = native.widthPoints,
                        heightPoints = native.heightPoints,
                        rotation = native.rotation,
                        hasTextLayer = true,
                        charCount = alnum,
                        textExtractedAt = now,
                        ocrState = OcrState.NOT_NEEDED,
                    )
                    contentRepository.replacePageText(record, blocks, SearchEntries.forBlocks(doc.id, pageIndex, blocks))
                    accumulator.addPage(analysis)
                } else if (allowOcr) {
                    val ocr = runCatching { ocrProvider.get().recognizePage(doc.id, pageIndex, priority) }.getOrNull()
                    if (ocr != null && ocr.succeeded && ocr.blocks.isNotEmpty() && native != null) {
                        // OCR blocks are already persisted; derive paragraphs/sections heuristically from them.
                        val ocrLines = ocr.lines
                        if (ocrLines.isNotEmpty()) {
                            val ocrPage = PageLines(pageIndex, native.widthPoints.coerceAtLeast(1f), native.heightPoints.coerceAtLeast(1f), ocrLines)
                            val analysis = analyzer.analyzePage(ocrPage, profile)
                            if (analysis.blocks.isNotEmpty()) {
                                val ocrBlocks = analysis.blocks.map { it.toTextBlock(doc.id).copy(isOcr = true) }
                                val record = PageRecord(
                                    documentId = doc.id,
                                    pageIndex = pageIndex,
                                    widthPoints = native.widthPoints,
                                    heightPoints = native.heightPoints,
                                    rotation = native.rotation,
                                    hasTextLayer = false,
                                    charCount = ocrBlocks.sumOf { b -> b.text.count { it.isLetterOrDigit() } },
                                    textExtractedAt = now,
                                    ocrState = OcrState.DONE,
                                    ocrConfidence = ocr.averageConfidence,
                                    ocrAt = now,
                                )
                                contentRepository.replacePageText(record, ocrBlocks, SearchEntries.forBlocks(doc.id, pageIndex, ocrBlocks))
                                accumulator.addPage(analysis)
                            }
                        }
                    }
                } else if (contentRepository.getPage(doc.id, pageIndex)?.textExtractedAt == null) {
                    val record = PageRecord(
                        documentId = doc.id,
                        pageIndex = pageIndex,
                        widthPoints = native?.widthPoints ?: 0f,
                        heightPoints = native?.heightPoints ?: 0f,
                        rotation = native?.rotation ?: 0,
                        hasTextLayer = false,
                        charCount = alnum,
                        textExtractedAt = now,
                        ocrState = OcrState.REQUIRED,
                    )
                    contentRepository.replacePageText(record, emptyList(), emptyList())
                }
                onProgress?.invoke(pageIndex + 1, pageCount)
            }

            // 3. Confirm headers/footers, merge outline and build sections.
            val result = accumulator.finalize(pageCount)
            for (r in result.retypeBlocks) {
                contentRepository.updateBlockType(doc.id, blockId(doc.id, r.pageIndex, r.orderIndex), r.newType)
            }
            for ((page, order) in result.headerFooterBlocks) {
                contentRepository.deleteSearchEntryForBlock(doc.id, blockId(doc.id, page, order))
            }
            val sections = result.sections.map { s ->
                DocumentSection(
                    id = "${doc.id}:s${s.orderIndex}",
                    documentId = doc.id,
                    title = s.title,
                    level = s.level,
                    startPage = s.startPage,
                    endPage = s.endPage,
                    parentId = s.parentIndex?.let { "${doc.id}:s$it" },
                    orderIndex = s.orderIndex,
                    source = s.source,
                )
            }
            contentRepository.replaceSections(doc.id, sections)
            contentRepository.assignBlockSections(doc.id, sections)
            val doneAt = System.currentTimeMillis()
            documentRepository.updateStructureState(doc.id, doneAt, doneAt)
            documentRepository.updateIndexingState(doc.id, IndexingState.INDEXED)
            documentRepository.updateTextLayerAvailability(doc.id, if (anyTextLayer) true else null)
            if (result.title != null && doc.title == null) {
                runCatching { documentRepository.updatePdfInfo(doc.id, pageCount, result.title, doc.author ?: handle.metadata.author) }
            }
            completed = true
            return StructureResult(doc.id, pageCount, sections)
        } finally {
            sessionManager.release(handle)
            if (!completed) {
                withContext(NonCancellable) {
                    runCatching { documentRepository.updateIndexingState(doc.id, IndexingState.NONE) }
                }
            }
        }
    }

    private suspend fun extractNativeText(handle: PdfHandle, pageIndex: Int): ExtractedPageText? = try {
        engine.extractPageText(handle, pageIndex)
    } catch (e: PdfEngineException) {
        null
    }

    companion object {
        private const val SAMPLE_PAGES = 16

        fun blockId(documentId: String, pageIndex: Int, orderIndex: Int): String = "$documentId:p$pageIndex:b$orderIndex"

        fun samplePageIndices(pageCount: Int, maxSamples: Int): List<Int> {
            if (pageCount <= 0) return emptyList()
            if (pageCount <= maxSamples) return (0 until pageCount).toList()
            return (0 until maxSamples).map { i -> (i.toLong() * (pageCount - 1) / (maxSamples - 1)).toInt() }.distinct()
        }
    }
}

internal fun AnalyzedBlock.toTextBlock(documentId: String): TextBlock = TextBlock(
    id = DocumentStructureService.blockId(documentId, pageIndex, orderIndex),
    documentId = documentId,
    pageIndex = pageIndex,
    orderIndex = orderIndex,
    text = text,
    type = type,
    bounds = bounds,
    fontSize = fontSize,
    fontName = fontName,
    isOcr = false,
)

@Module
@InstallIn(SingletonComponent::class)
abstract class DocumentStructureModule {
    @Binds
    @Singleton
    abstract fun bindDocumentTextProvider(impl: DocumentStructureService): DocumentTextProvider
}
