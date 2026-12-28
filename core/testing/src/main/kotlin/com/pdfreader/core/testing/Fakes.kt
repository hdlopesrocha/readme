package com.pdfreader.core.testing

import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.DocumentVersion
import com.pdfreader.core.common.model.ExtractedPageText
import com.pdfreader.core.common.model.ExtractedTextLine
import com.pdfreader.core.common.model.FolderGrant
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.LibrarySort
import com.pdfreader.core.common.model.OcrState
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PageRecord
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.ReaderTheme
import com.pdfreader.core.common.model.SearchEntry
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.StructureResult
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.ThemeMode
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.common.model.TtsProgress
import com.pdfreader.core.common.model.UserPreferences
import com.pdfreader.core.common.model.ViewerMode
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.port.AppLogger
import com.pdfreader.core.common.port.DocumentTextProvider
import com.pdfreader.core.common.repository.AnnotationRepository
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Deterministic text fixtures used by structure, OCR-mapping and TTS unit tests. */
object Fixtures {
    const val ENGLISH_BODY =
        "The quick brown fox jumps over the lazy dog while the reader follows the story with attention. " +
            "This second sentence exists to make the paragraph long enough for splitting tests and other checks."

    const val PORTUGUESE_BODY =
        "O rápido raposa castanha salta por cima do cão preguiçoso enquanto o leitor acompanha a história com atenção. " +
            "Esta segunda frase existe para tornar o parágrafo suficientemente longo para testes de divisão e outras verificações."

    const val MIXED_PORTUGUESE =
        "Este capítulo apresenta os conceitos fundamentais da leitura assistida. O utilizador pode ouvir o texto enquanto acompanha a página."

    const val MIXED_ENGLISH =
        "This section explains incremental speech synthesis. The reader should start playing as soon as the first chunk is ready."

    fun block(
        id: String,
        page: Int = 0,
        order: Int = 0,
        text: String,
        type: BlockType = BlockType.PARAGRAPH,
        bounds: PageRect = PageRect(0.1f, 0.1f + order * 0.08f, 0.9f, 0.16f + order * 0.08f),
        sectionId: String? = null,
        fontSize: Float? = 11f,
        isOcr: Boolean = false,
    ): TextBlock = TextBlock(
        id = id,
        documentId = "doc-1",
        pageIndex = page,
        orderIndex = order,
        text = text,
        type = type,
        bounds = bounds,
        sectionId = sectionId,
        fontSize = fontSize,
        isOcr = isOcr,
    )

    fun line(
        text: String,
        top: Float,
        bottom: Float = top + 0.02f,
        left: Float = 0.1f,
        right: Float = 0.9f,
        fontSize: Float = 11f,
        bold: Boolean = false,
        fontName: String? = "TimesNewRomanPSMT",
    ): ExtractedTextLine = ExtractedTextLine(
        text = text,
        bounds = PageRect(left, top, right, bottom),
        fontSize = fontSize,
        fontName = fontName,
        bold = bold,
    )

    fun page(
        index: Int,
        lines: List<ExtractedTextLine>,
        widthPoints: Float = 595f,
        heightPoints: Float = 842f,
        rotation: Int = 0,
    ): ExtractedPageText = ExtractedPageText(index, widthPoints, heightPoints, rotation, lines)

    fun document(
        id: String = "doc-1",
        displayName: String = "Sample.pdf",
        sizeBytes: Long = 1024L,
        lastModified: Long = 1000L,
        folderId: Long? = 1L,
    ): Document = Document(
        id = id,
        uri = "content://test/document/$id",
        displayName = displayName,
        sizeBytes = sizeBytes,
        lastModified = lastModified,
        folderId = folderId,
        relativePath = displayName,
        addedAt = 1000L,
    )
}

class FakePreferencesRepository(initial: UserPreferences = UserPreferences()) : PreferencesRepository {
    private val state = MutableStateFlow(initial)
    override val preferences: Flow<UserPreferences> = state

    private fun update(transform: (UserPreferences) -> UserPreferences) {
        state.value = transform(state.value)
    }

    override suspend fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }
    override suspend fun setReaderTheme(theme: ReaderTheme) = update { it.copy(readerTheme = theme) }
    override suspend fun setDefaultViewerMode(mode: ViewerMode) = update { it.copy(defaultViewerMode = mode) }
    override suspend fun setDefaultSort(sort: LibrarySort) = update { it.copy(defaultSort = sort) }
    override suspend fun setTtsSpeed(speed: Float) = update { it.copy(ttsSpeed = speed) }
    override suspend fun setEnglishVariant(variant: SpeechLanguage) = update { it.copy(englishVariant = variant) }
    override suspend fun setTtsBackend(backend: TtsBackendType) = update { it.copy(ttsBackend = backend) }
    override suspend fun setAutoContinue(enabled: Boolean) = update { it.copy(autoContinue = enabled) }
    override suspend fun setFollowPlayback(enabled: Boolean) = update { it.copy(followPlayback = enabled) }
    override suspend fun setPreferredVoice(language: SpeechLanguage, voiceName: String?) = update {
        when (language) {
            SpeechLanguage.PT_PT -> it.copy(preferredVoicePt = voiceName)
            SpeechLanguage.EN_US -> it.copy(preferredVoiceEnUs = voiceName)
            SpeechLanguage.EN_GB -> it.copy(preferredVoiceEnGb = voiceName)
        }
    }
    override suspend fun setPreferredGender(language: SpeechLanguage, gender: VoiceGender) = update {
        if (language.isPortuguese) it.copy(preferredGenderPt = gender) else it.copy(preferredGenderEn = gender)
    }
    override suspend fun setChunkLookahead(count: Int) = update { it.copy(chunkLookahead = count) }
    override suspend fun setPreferPdfium(prefer: Boolean) = update { it.copy(preferPdfium = prefer) }
    override suspend fun setKeepScreenOn(enabled: Boolean) = update { it.copy(keepScreenOn = enabled) }
    override suspend fun setSpatialPreferences(value: com.pdfreader.core.common.model.SpatialPreferences) =
        update { it.copy(spatial = value.sanitized()) }
}

class FakeLogger : AppLogger {
    val messages = mutableListOf<String>()
    override fun d(tag: String, message: String) { messages.add("D/$tag: $message") }
    override fun w(tag: String, message: String, throwable: Throwable?) { messages.add("W/$tag: $message") }
    override fun e(tag: String, message: String, throwable: Throwable?) { messages.add("E/$tag: $message") }
}

/** In-memory DocumentTextProvider for pipeline, TTS and sync tests. */
class FakeDocumentTextProvider(
    private val pages: Map<Int, List<TextBlock>>,
    private val sections: List<DocumentSection> = emptyList(),
) : DocumentTextProvider {
    val requestedPages = mutableListOf<Pair<Int, Priority>>()
    var structureBuilt = false

    override suspend fun ensurePageText(documentId: String, pageIndex: Int, priority: Priority, allowOcr: Boolean): List<TextBlock> {
        requestedPages.add(pageIndex to priority)
        return pages[pageIndex].orEmpty()
    }

    override suspend fun ensureStructure(
        documentId: String,
        priority: Priority,
        allowOcr: Boolean,
        onProgress: ((Int, Int) -> Unit)?,
    ): StructureResult {
        structureBuilt = true
        val total = pages.size
        pages.keys.sorted().forEachIndexed { i, _ -> onProgress?.invoke(i + 1, total) }
        return StructureResult(documentId, total, sections)
    }

    override suspend fun getStructure(documentId: String): StructureResult? =
        if (structureBuilt) StructureResult(documentId, pages.size, sections) else null

    override fun observeSections(documentId: String): Flow<List<DocumentSection>> = MutableStateFlow(sections)

    override suspend fun isPageTextCached(documentId: String, pageIndex: Int): Boolean = pages.containsKey(pageIndex)

    override suspend fun isPageOcr(documentId: String, pageIndex: Int): Boolean =
        pages[pageIndex].orEmpty().any { it.isOcr }

    override suspend fun pageCount(documentId: String): Int = (pages.keys.maxOrNull() ?: -1) + 1
}

class InMemoryDocumentRepository : DocumentRepository {
    private val documents = MutableStateFlow<Map<String, Document>>(emptyMap())
    private val folders = MutableStateFlow<Map<Long, FolderGrant>>(emptyMap())

    fun seed(vararg docs: Document) {
        documents.value = documents.value + docs.associateBy { it.id }
    }

    override fun observeAllDocuments(): Flow<List<Document>> = documents.map { it.values.toList() }
    override fun observeDocumentsInFolder(folderId: Long?): Flow<List<Document>> =
        documents.map { m -> m.values.filter { folderId == null || it.folderId == folderId } }

    override fun observeRecents(limit: Int): Flow<List<Document>> =
        documents.map { m -> m.values.filter { it.lastOpenedAt != null }.sortedByDescending { it.lastOpenedAt }.take(limit) }

    override fun observeFavorites(): Flow<List<Document>> = documents.map { m -> m.values.filter { it.isFavorite } }
    override fun observeDocument(id: String): Flow<Document?> = documents.map { it[id] }
    override suspend fun getDocument(id: String): Document? = documents.value[id]
    override suspend fun getDocuments(ids: List<String>): List<Document> = ids.mapNotNull { documents.value[it] }
    override suspend fun getDocumentsInFolder(folderId: Long): List<Document> = documents.value.values.filter { it.folderId == folderId }
    override suspend fun upsertDocuments(documents: List<Document>) {
        this.documents.value = this.documents.value + documents.associateBy { it.id }
    }
    override suspend fun updateDocument(document: Document) { documents.value = documents.value + (document.id to document) }
    override suspend fun deleteDocuments(ids: List<String>) { documents.value = documents.value - ids.toSet() }
    override suspend fun setFavorite(id: String, favorite: Boolean) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(isFavorite = favorite)) }
    }
    override suspend fun markOpened(id: String, at: Long) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(lastOpenedAt = at)) }
    }
    override suspend fun updateThumbnail(id: String, path: String?) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(thumbnailPath = path)) }
    }
    override suspend fun updatePdfInfo(id: String, pageCount: Int, title: String?, author: String?) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(pageCount = pageCount, title = title, author = author)) }
    }
    override suspend fun updateIndexingState(id: String, state: IndexingState) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(indexingState = state)) }
    }
    override suspend fun updateAccessibility(id: String, accessible: Boolean) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(accessible = accessible)) }
    }
    override suspend fun updateStructureState(id: String, structureAt: Long?, lastIndexedAt: Long?) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(structureAt = structureAt, lastIndexedAt = lastIndexedAt)) }
    }
    override suspend fun updateDocumentVersion(id: String, version: DocumentVersion) {
        documents.value[id]?.let {
            documents.value = documents.value + (id to it.copy(sizeBytes = version.sizeBytes, lastModified = version.lastModified, fingerprint = version.fingerprint))
        }
    }
    override suspend fun updateTextLayerAvailability(id: String, available: Boolean?) {
        documents.value[id]?.let { documents.value = documents.value + (id to it.copy(textLayerAvailable = available)) }
    }
    override suspend fun searchByFilename(query: String, limit: Int): List<Document> =
        documents.value.values.filter { it.displayName.contains(query, ignoreCase = true) }.take(limit)
}

/** In-memory DocumentContentRepository mirroring the transactional behaviour of the Room one. */
class InMemoryDocumentContentRepository : DocumentContentRepository {
    private val pages = LinkedHashMap<Pair<String, Int>, PageRecord>()
    private val blocks = LinkedHashMap<Pair<String, Int>, List<TextBlock>>()
    private val sections = LinkedHashMap<String, List<DocumentSection>>()
    private val searchEntries = LinkedHashMap<Pair<String, Int>, List<SearchEntry>>()
    val derivedDataDeleted = mutableListOf<String>()

    override suspend fun getPage(documentId: String, pageIndex: Int): PageRecord? = pages[documentId to pageIndex]
    override suspend fun getPages(documentId: String): List<PageRecord> = pages.filterKeys { it.first == documentId }.values.sortedBy { it.pageIndex }
    override suspend fun upsertPage(page: PageRecord) { pages[page.documentId to page.pageIndex] = page }

    override suspend fun getBlocksForPage(documentId: String, pageIndex: Int): List<TextBlock> = blocks[documentId to pageIndex].orEmpty()
    override suspend fun getAllBlocks(documentId: String): List<TextBlock> =
        blocks.filterKeys { it.first == documentId }.toSortedMap(compareBy({ it.second })).values.flatten()

    override suspend fun getBlocksForSection(documentId: String, sectionId: String, limit: Int): List<TextBlock> =
        getAllBlocks(documentId).filter { it.sectionId == sectionId }.take(limit)

    override suspend fun replacePageText(page: PageRecord, blocks: List<TextBlock>, searchEntries: List<SearchEntry>) {
        val key = page.documentId to page.pageIndex
        pages[key] = page
        this.blocks[key] = blocks
        this.searchEntries[key] = searchEntries
    }

    override suspend fun updateBlockType(documentId: String, blockId: String, type: BlockType) {
        for ((key, list) in blocks.toList()) {
            if (key.first == documentId && list.any { it.id == blockId }) {
                blocks[key] = list.map { if (it.id == blockId) it.copy(type = type) else it }
            }
        }
    }

    override suspend fun deleteSearchEntryForBlock(documentId: String, blockId: String) {
        for ((key, list) in searchEntries.toList()) {
            if (key.first == documentId) searchEntries[key] = list.filter { it.blockId != blockId }
        }
    }

    override suspend fun updatePageOcrState(documentId: String, pageIndex: Int, state: OcrState, confidence: Float?, at: Long?) {
        val key = documentId to pageIndex
        pages[key]?.let { pages[key] = it.copy(ocrState = state, ocrConfidence = confidence, ocrAt = at) }
    }

    override suspend fun getSections(documentId: String): List<DocumentSection> = sections[documentId].orEmpty()
    override fun observeSections(documentId: String): Flow<List<DocumentSection>> = MutableStateFlow(sections[documentId].orEmpty())
    override suspend fun replaceSections(documentId: String, sections: List<DocumentSection>) { this.sections[documentId] = sections }

    override suspend fun assignBlockSections(documentId: String, sections: List<DocumentSection>) {
        val ordered = sections.sortedWith(compareBy({ it.startPage }, { it.orderIndex }))
        for ((key, list) in blocks.toList()) {
            if (key.first != documentId) continue
            blocks[key] = list.map { block ->
                val owner = ordered.lastOrNull { block.pageIndex in it.startPage..it.endPage }
                block.copy(sectionId = owner?.id)
            }
        }
    }

    override suspend fun deleteDerivedData(documentId: String) {
        derivedDataDeleted.add(documentId)
        pages.keys.removeAll { it.first == documentId }
        blocks.keys.removeAll { it.first == documentId }
        sections.remove(documentId)
        searchEntries.keys.removeAll { it.first == documentId }
    }
}

class InMemoryReadingProgressRepository : ReadingProgressRepository {
    private val state = MutableStateFlow<Map<String, ReadingProgress>>(emptyMap())
    override fun observeProgress(documentId: String): Flow<ReadingProgress?> = state.map { it[documentId] }
    override fun observeAllProgress(): Flow<List<ReadingProgress>> = state.map { it.values.toList() }
    override suspend fun getProgress(documentId: String): ReadingProgress? = state.value[documentId]
    override suspend fun saveProgress(progress: ReadingProgress) { state.value = state.value + (progress.documentId to progress) }
}

class InMemoryBookmarkRepository : BookmarkRepository {
    private val state = MutableStateFlow<Map<String, Bookmark>>(emptyMap())
    override fun observeForDocument(documentId: String): Flow<List<Bookmark>> =
        state.map { m -> m.values.filter { it.documentId == documentId }.sortedBy { it.pageIndex } }
    override fun observeAll(): Flow<List<Bookmark>> = state.map { m -> m.values.sortedByDescending { it.createdAt } }
    override suspend fun get(id: String): Bookmark? = state.value[id]
    override suspend fun upsert(bookmark: Bookmark) { state.value = state.value + (bookmark.id to bookmark) }
    override suspend fun delete(id: String) { state.value = state.value - id }
}

class InMemoryAnnotationRepository : AnnotationRepository {
    private val state = MutableStateFlow<Map<String, Annotation>>(emptyMap())
    override fun observeAll(): Flow<List<Annotation>> = state.map { it.values.sortedWith(compareBy({ a -> a.documentId }, { a -> a.pageIndex })) }
    override fun observeForDocument(documentId: String): Flow<List<Annotation>> =
        state.map { m -> m.values.filter { it.documentId == documentId } }
    override fun observeForPage(documentId: String, pageIndex: Int): Flow<List<Annotation>> =
        state.map { m -> m.values.filter { it.documentId == documentId && it.pageIndex == pageIndex } }
    override suspend fun getForDocument(documentId: String): List<Annotation> = state.value.values.filter { it.documentId == documentId }
    override suspend fun upsert(annotation: Annotation) { state.value = state.value + (annotation.id to annotation) }
    override suspend fun delete(id: String) { state.value = state.value - id }
}

class InMemoryTtsProgressRepository : TtsProgressRepository {
    private val state = MutableStateFlow<Map<String, TtsProgress>>(emptyMap())
    override fun observe(documentId: String): Flow<TtsProgress?> = state.map { it[documentId] }
    override fun observeAll(): Flow<List<TtsProgress>> = state.map { it.values.toList() }
    override suspend fun get(documentId: String): TtsProgress? = state.value[documentId]
    override suspend fun save(progress: TtsProgress) { state.value = state.value + (progress.documentId to progress) }
    override suspend fun clear(documentId: String) { state.value = state.value - documentId }
}
