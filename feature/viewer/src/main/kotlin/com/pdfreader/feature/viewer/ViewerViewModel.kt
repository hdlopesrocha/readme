package com.pdfreader.feature.viewer

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.AnnotationType
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.BookmarkKind
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.FitMode
import com.pdfreader.core.common.model.HighlightColor
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PdfPageInfo
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.model.ReaderTheme
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.SearchHit
import com.pdfreader.core.common.model.SearchRequest
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.ThemeMode
import com.pdfreader.core.common.model.UserActivity
import com.pdfreader.core.common.model.ViewerMode
import com.pdfreader.core.common.port.AppException
import com.pdfreader.core.common.port.DocumentTextProvider
import com.pdfreader.core.common.port.TtsHighlight
import com.pdfreader.core.common.port.TtsPlaybackPort
import com.pdfreader.core.common.port.TtsPlayerSnapshot
import com.pdfreader.core.common.repository.AnnotationRepository
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.SearchRepository
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfEngineException
import com.pdfreader.core.pdfengine.engine.PdfHandle
import com.pdfreader.core.pdfengine.engine.PdfPasswordProtectedException
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import com.pdfreader.core.pdfengine.tiles.TileLevel
import com.pdfreader.core.pdfengine.tiles.TileRenderController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ViewerUiState(
    val loading: Boolean = true,
    val document: Document? = null,
    val engineType: String? = null,
    val pageCount: Int = 0,
    val pageInfos: Map<Int, PdfPageInfo> = emptyMap(),
    val currentPage: Int = 0,
    val sections: List<DocumentSection> = emptyList(),
    val annotations: List<Annotation> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val viewerMode: ViewerMode = ViewerMode.CONTINUOUS,
    val readerTheme: ReaderTheme = ReaderTheme.AUTO,
    val appThemeMode: ThemeMode = ThemeMode.SYSTEM,
    val fitMode: FitMode = FitMode.FIT_WIDTH,
    val zoom: Float = 1f,
    val forceTwoPage: Boolean = false,
    val followPlayback: Boolean = true,
    val selectedBlock: TextBlock? = null,
    val selectedBlockPage: Int? = null,
    val pageBlocks: Map<Int, List<TextBlock>> = emptyMap(),
    val toast: String? = null,
    val error: String? = null,
    val searchQuery: String = "",
    val searchResults: List<SearchHit> = emptyList(),
    val searchRunning: Boolean = false,
    val highlightedBlocks: Set<String> = emptySet(),
    val structureBuilding: Boolean = false,
    val structureProgress: Pair<Int, Int>? = null,
    val isFavorite: Boolean = false,
    val spatialReadingMode: ReadingMode = ReadingMode.STANDARD,
)

@HiltViewModel
class ViewerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val annotationRepository: AnnotationRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val searchRepository: SearchRepository,
    private val contentRepository: DocumentContentRepository,
    private val textProvider: DocumentTextProvider,
    val tileController: TileRenderController,
    private val sessionManager: PdfSessionManager,
    private val engine: PdfEngine,
    private val preferences: PreferencesRepository,
    private val tts: TtsPlaybackPort,
    private val coordinator: ProcessingCoordinator,
) : ViewModel() {

    val documentId: String = savedStateHandle.get<String>("documentId") ?: ""
    private val startPageArg: Int = savedStateHandle.get<Int>("page") ?: 0
    private val queryArg: String? = savedStateHandle.get<String>("query")?.let { Uri.decode(it) }?.takeIf { it.isNotBlank() }

    private val _state = MutableStateFlow(ViewerUiState())
    val state: StateFlow<ViewerUiState> = _state.asStateFlow()

    val ttsSnapshot: StateFlow<TtsPlayerSnapshot> = tts.snapshot
    val ttsHighlight: StateFlow<TtsHighlight?> = tts.highlight

    private val _jumpEvents = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val jumpEvents: SharedFlow<Int> = _jumpEvents

    private var handle: PdfHandle? = null
    private var currentPage = 0
    private var prefetchJob: Job? = null
    private var searchJob: Job? = null
    private var prefsInitialised = false
    private val releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Conflated channel consumed by releaseScope so the last visited page is written even when
    // the ViewModel is cleared immediately after leaving the viewer (viewModelScope is cancelled).
    private val progressUpdates = Channel<Int>(Channel.CONFLATED)

    fun currentHandle(): PdfHandle? = handle

    init {
        coordinator.setActivity(UserActivity.VIEWING_PAGE)
        releaseScope.launch {
            for (page in progressUpdates) persistProgress(page)
        }
        observeData()
        viewModelScope.launch { openDocument() }
        queryArg?.let { q ->
            _state.update { it.copy(searchQuery = q) }
            viewModelScope.launch {
                delay(350)
                submitSearch(q, jumpToFirst = true)
            }
        }
    }

    private fun observeData() {
        viewModelScope.launch {
            combine(
                documentRepository.observeDocument(documentId),
                annotationRepository.observeForDocument(documentId),
                bookmarkRepository.observeForDocument(documentId),
                contentRepository.observeSections(documentId),
                preferences.preferences,
            ) { doc, annotations, bookmarks, sections, prefs ->
                DataBundle(doc, annotations, bookmarks, sections, prefs)
            }.collect { bundle ->
                val doc = bundle.document
                _state.update { s ->
                    var next = s.copy(
                        document = doc ?: s.document,
                        isFavorite = doc?.isFavorite ?: s.isFavorite,
                        annotations = bundle.annotations,
                        bookmarks = bundle.bookmarks,
                        sections = bundle.sections,
                        appThemeMode = bundle.prefs.themeMode,
                        followPlayback = bundle.prefs.followPlayback,
                        spatialReadingMode = bundle.prefs.spatial.readingMode,
                    )
                    if (!prefsInitialised) {
                        prefsInitialised = true
                        next = next.copy(
                            viewerMode = bundle.prefs.defaultViewerMode,
                            readerTheme = bundle.prefs.readerTheme,
                        )
                    }
                    next
                }
            }
        }
    }

    private data class DataBundle(
        val document: Document?,
        val annotations: List<Annotation>,
        val bookmarks: List<Bookmark>,
        val sections: List<DocumentSection>,
        val prefs: com.pdfreader.core.common.model.UserPreferences,
    )

    private suspend fun openDocument() {
        try {
            val doc = documentRepository.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found in the library.") }
                return
            }
            if (!doc.accessible) {
                _state.update { it.copy(loading = false, document = doc, error = "This document is no longer accessible. Its folder permission may have been revoked or the file was moved.") }
                return
            }
            val h = sessionManager.acquire(documentId, doc.uri)
            handle = h
            if (doc.pageCount != null && doc.pageCount != h.pageCount) {
                // The file changed and its page count differs: derived data can no longer be trusted.
                contentRepository.deleteDerivedData(doc.id)
                documentRepository.updateDocument(
                    doc.copy(
                        pageCount = h.pageCount,
                        structureAt = null,
                        lastIndexedAt = null,
                        indexingState = IndexingState.NONE,
                        thumbnailPath = null,
                        textLayerAvailable = null,
                    ),
                )
                readingProgressRepository.saveProgress(ReadingProgress(doc.id, 0, 0f, null, System.currentTimeMillis()))
            } else if (doc.pageCount == null || (doc.title == null && h.metadata.title != null)) {
                runCatching {
                    documentRepository.updatePdfInfo(doc.id, h.pageCount, doc.title ?: h.metadata.title, doc.author ?: h.metadata.author)
                }
            }
            runCatching { documentRepository.markOpened(doc.id) }
            val progress = runCatching { readingProgressRepository.getProgress(doc.id) }.getOrNull()
            val initialPage = (if (startPageArg > 0) startPageArg else (progress?.pageIndex ?: 0))
                .coerceIn(0, (h.pageCount - 1).coerceAtLeast(0))
            currentPage = initialPage
            _state.update {
                it.copy(
                    loading = false,
                    document = doc.copy(pageCount = h.pageCount),
                    engineType = h.engineType.name,
                    pageCount = h.pageCount,
                    currentPage = initialPage,
                )
            }
            ensurePageInfo(initialPage)
            ensurePageBlocks(initialPage)
            prefetchAround(initialPage)
            viewModelScope.launch { buildStructureIfNeeded() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PdfPasswordProtectedException) {
            _state.update { it.copy(loading = false, error = e.message ?: "This PDF is password protected.") }
        } catch (e: PdfEngineException) {
            _state.update { it.copy(loading = false, error = e.message ?: "The document could not be opened.") }
        } catch (e: AppException) {
            _state.update { it.copy(loading = false, error = e.message ?: "The document is not accessible.") }
        } catch (e: Throwable) {
            _state.update { it.copy(loading = false, error = "The document could not be opened: ${e.message}") }
        }
    }

    private suspend fun buildStructureIfNeeded() {
        val doc = runCatching { documentRepository.getDocument(documentId) }.getOrNull() ?: return
        if (doc.structureAt != null) return
        _state.update { it.copy(structureBuilding = true) }
        try {
            textProvider.ensureStructure(documentId, Priority.P4, allowOcr = false) { done, total ->
                _state.update { it.copy(structureProgress = done to total) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Structure building is a background enhancement; the viewer keeps working without it.
        } finally {
            _state.update { it.copy(structureBuilding = false, structureProgress = null) }
        }
    }

    fun buildStructureNow() {
        viewModelScope.launch { buildStructureIfNeeded() }
    }

    fun ensurePageInfo(page: Int) {
        val h = handle ?: return
        if (page !in 0 until h.pageCount) return
        if (_state.value.pageInfos.containsKey(page)) return
        viewModelScope.launch {
            val info = runCatching { engine.pageInfo(h, page) }.getOrNull() ?: return@launch
            _state.update { it.copy(pageInfos = it.pageInfos + (page to info)) }
        }
    }

    private suspend fun pageInfoFor(page: Int): PdfPageInfo? {
        _state.value.pageInfos[page]?.let { return it }
        val h = handle ?: return null
        val info = runCatching { engine.pageInfo(h, page) }.getOrNull() ?: return null
        _state.update { it.copy(pageInfos = it.pageInfos + (page to info)) }
        return info
    }

    fun ensurePageBlocks(page: Int) {
        if (_state.value.pageBlocks.containsKey(page)) return
        val doc = _state.value.document ?: return
        if (!doc.accessible || _state.value.loading) return
        viewModelScope.launch {
            val blocks = runCatching { textProvider.ensurePageText(documentId, page, Priority.P1, allowOcr = true) }
                .getOrElse { emptyList() }
            _state.update { it.copy(pageBlocks = it.pageBlocks + (page to blocks)) }
        }
    }

    fun onPageChanged(page: Int) {
        if (page == currentPage) return
        currentPage = page
        _state.update { it.copy(currentPage = page, selectedBlock = null, selectedBlockPage = null) }
        viewModelScope.launch {
            ensurePageInfo(page)
            ensurePageBlocks(page)
        }
        progressUpdates.trySend(page)
        prefetchAround(page)
    }

    /** Queues a save of the current page. Survives ViewModel clearing and process backgrounding. */
    fun saveProgressNow() {
        progressUpdates.trySend(currentPage)
    }

    private suspend fun persistProgress(page: Int) {
        runCatching {
            readingProgressRepository.saveProgress(
                ReadingProgress(
                    documentId = documentId,
                    pageIndex = page,
                    pageProgress = 0f,
                    blockId = _state.value.pageBlocks[page]?.firstOrNull()?.id,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun prefetchAround(page: Int) {
        val h = handle ?: return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            for (target in listOf(page + 1, page - 1)) {
                if (target !in 0 until h.pageCount) continue
                val info = pageInfoFor(target) ?: continue
                tileController.prefetchPage(h, target, info.aspectRatio, TileLevel.forDisplayWidth(768))
            }
        }
    }

    fun jumpToPage(page: Int) {
        val clamped = page.coerceIn(0, (_state.value.pageCount - 1).coerceAtLeast(0))
        onPageChanged(clamped)
        _jumpEvents.tryEmit(clamped)
    }

    // ------------------------------------------------------------------ view options

    fun setZoom(zoom: Float) {
        _state.update { it.copy(zoom = zoom.coerceIn(0.4f, 5f), fitMode = FitMode.FREE) }
    }

    fun zoomBy(factor: Float) = setZoom(_state.value.zoom * factor)

    fun toggleDoubleTapZoom() = setZoom(if (_state.value.zoom > 1.05f) 1f else 2f)

    fun fitWidth() {
        _state.update { it.copy(fitMode = FitMode.FIT_WIDTH, zoom = 1f) }
    }

    fun fitPage(viewportWidth: Float, viewportHeight: Float) {
        val aspect = _state.value.pageInfos[_state.value.currentPage]?.aspectRatio ?: 1.414f
        if (viewportWidth <= 0f) {
            _state.update { it.copy(fitMode = FitMode.FIT_PAGE, zoom = 1f) }
            return
        }
        val target = (viewportHeight / (viewportWidth * aspect)).coerceIn(0.4f, 1f)
        _state.update { it.copy(fitMode = FitMode.FIT_PAGE, zoom = target) }
    }

    fun setViewerMode(mode: ViewerMode) {
        _state.update { it.copy(viewerMode = mode, zoom = 1f, fitMode = FitMode.FIT_WIDTH, forceTwoPage = false, selectedBlock = null) }
    }

    fun setForceTwoPage(force: Boolean) {
        _state.update { it.copy(forceTwoPage = force) }
    }

    fun setReaderTheme(theme: ReaderTheme) {
        viewModelScope.launch { runCatching { preferences.setReaderTheme(theme) } }
        _state.update { it.copy(readerTheme = theme) }
    }

    fun setFollowPlayback(enabled: Boolean) {
        viewModelScope.launch { runCatching { preferences.setFollowPlayback(enabled) } }
        _state.update { it.copy(followPlayback = enabled) }
    }

    fun onManualScrollAway(visiblePage: Int) {
        val s = _state.value
        val hl = ttsHighlight.value
        if (s.followPlayback && hl != null && hl.documentId == documentId && hl.pageIndex != visiblePage) {
            setFollowPlayback(false)
        }
    }

    fun toggleFavorite() {
        val doc = _state.value.document ?: return
        viewModelScope.launch {
            runCatching { documentRepository.setFavorite(doc.id, !doc.isFavorite) }
                .onFailure { _state.update { it.copy(toast = "Could not update favourite") } }
        }
    }

    // ------------------------------------------------------------------ text selection & annotations

    fun onPageTap(page: Int, x: Float, y: Float) {
        val blocks = _state.value.pageBlocks[page].orEmpty()
        val hit = blocks
            .filter { it.bounds.contains(x, y) && it.text.isNotBlank() }
            .minByOrNull { it.bounds.width * it.bounds.height }
        _state.update { it.copy(selectedBlock = hit, selectedBlockPage = if (hit != null) page else null) }
    }

    fun selectBlock(block: TextBlock, page: Int) {
        _state.update { it.copy(selectedBlock = block, selectedBlockPage = page) }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedBlock = null, selectedBlockPage = null) }
    }

    private fun sectionForPage(page: Int): String? =
        _state.value.sections.lastOrNull { page in it.startPage..it.endPage }?.id

    fun addHighlight(page: Int, rects: List<PageRect>, color: HighlightColor, text: String? = null, blockId: String? = null) {
        if (rects.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val highlight = Annotation(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                type = AnnotationType.HIGHLIGHT,
                color = color,
                rects = rects.map { it.clamp01() },
                text = text,
                sectionId = sectionForPage(page),
                blockId = blockId,
                createdAt = now,
                updatedAt = now,
            )
            runCatching { annotationRepository.upsert(highlight) }
                .onSuccess { _state.update { it.copy(toast = "Highlight added", selectedBlock = null, selectedBlockPage = null) } }
                .onFailure { _state.update { it.copy(toast = "Could not save highlight") } }
        }
    }

    fun addNote(page: Int, rect: PageRect, note: String, blockId: String? = null, text: String? = null) {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val annotation = Annotation(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                type = AnnotationType.NOTE,
                color = null,
                rects = listOf(rect.clamp01()),
                text = text,
                note = trimmed,
                sectionId = sectionForPage(page),
                blockId = blockId,
                createdAt = now,
                updatedAt = now,
            )
            runCatching { annotationRepository.upsert(annotation) }
                .onSuccess { _state.update { it.copy(toast = "Note added", selectedBlock = null, selectedBlockPage = null) } }
                .onFailure { _state.update { it.copy(toast = "Could not save note") } }
        }
    }

    fun updateAnnotation(annotation: Annotation, note: String) {
        viewModelScope.launch {
            runCatching { annotationRepository.upsert(annotation.copy(note = note.trim(), updatedAt = System.currentTimeMillis())) }
        }
    }

    fun deleteAnnotation(id: String) {
        viewModelScope.launch { runCatching { annotationRepository.delete(id) } }
    }

    fun addPageBookmark() {
        val page = _state.value.currentPage
        viewModelScope.launch {
            val bookmark = Bookmark(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                sectionId = sectionForPage(page),
                kind = BookmarkKind.PAGE,
                label = "Page ${page + 1}",
                createdAt = System.currentTimeMillis(),
            )
            runCatching { bookmarkRepository.upsert(bookmark) }
                .onSuccess { _state.update { it.copy(toast = "Bookmark added on page ${page + 1}") } }
        }
    }

    fun addPassageBookmark(block: TextBlock, page: Int) {
        viewModelScope.launch {
            val bookmark = Bookmark(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                sectionId = block.sectionId ?: sectionForPage(page),
                blockId = block.id,
                textOffset = 0,
                kind = BookmarkKind.PASSAGE,
                label = block.text.take(60),
                snippet = block.text.take(180),
                createdAt = System.currentTimeMillis(),
            )
            runCatching { bookmarkRepository.upsert(bookmark) }
                .onSuccess { _state.update { it.copy(toast = "Passage bookmarked", selectedBlock = null, selectedBlockPage = null) } }
        }
    }

    fun addTtsPassageBookmark(snapshot: TtsPlayerSnapshot) {
        if (snapshot.documentId != documentId || snapshot.chunkId == null) return
        viewModelScope.launch {
            val bookmark = Bookmark(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = snapshot.pageIndex ?: 0,
                sectionId = snapshot.sectionId,
                blockId = snapshot.blockId,
                textOffset = snapshot.textOffset,
                kind = BookmarkKind.TTS_PASSAGE,
                label = (snapshot.chunkText ?: "Passage").take(60),
                snippet = snapshot.chunkText?.take(180),
                chunkOrdinal = snapshot.chunkOrdinal,
                sentenceIndex = snapshot.sentenceIndex,
                createdAt = System.currentTimeMillis(),
            )
            runCatching { bookmarkRepository.upsert(bookmark) }
                .onSuccess { _state.update { it.copy(toast = "Passage bookmarked for audio") } }
        }
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch { runCatching { bookmarkRepository.delete(id) } }
    }

    // ------------------------------------------------------------------ TTS control passthrough

    fun readFromBlock(block: TextBlock, page: Int) {
        _state.update { it.copy(selectedBlock = null, selectedBlockPage = null) }
        tts.playFromBlock(documentId, page, block.id)
    }

    fun playFromCurrentPage() = ttsSeekToCurrentPage()
    fun ttsSeekToCurrentPage(page: Int = currentPage) = tts.seekToPage(documentId, page)
    fun ttsTogglePlayPause() = tts.togglePlayPause()
    fun ttsPause() = tts.pause()
    fun ttsResume() = tts.resume()
    fun ttsStop() = tts.stop()
    fun ttsClearError() = tts.clearError()
    fun ttsNextChunk() = tts.nextChunk()
    fun ttsPreviousChunk() = tts.previousChunk()
    fun ttsNextParagraph() = tts.nextParagraph()
    fun ttsPreviousParagraph() = tts.previousParagraph()

    // ------------------------------------------------------------------ search

    fun onSearchQueryChange(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun submitSearch(query: String = _state.value.searchQuery, jumpToFirst: Boolean = false) {
        val q = query.trim()
        if (q.isEmpty()) {
            _state.update { it.copy(searchResults = emptyList(), searchRunning = false) }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(searchRunning = true) }
            val results = runCatching { searchRepository.search(SearchRequest(q, documentId = documentId, limit = 100)) }
                .getOrElse { emptyList() }
            _state.update { it.copy(searchResults = results, searchRunning = false) }
            runCatching { searchRepository.addHistory(q) }
            if (jumpToFirst) results.firstOrNull()?.let { openSearchHit(it) }
        }
    }

    fun openSearchHit(hit: SearchHit) {
        _state.update { it.copy(highlightedBlocks = setOf(hit.blockId), selectedBlock = null, selectedBlockPage = null) }
        ensurePageBlocks(hit.pageIndex)
        jumpToPage(hit.pageIndex)
    }

    fun clearSearchHighlights() {
        _state.update { it.copy(highlightedBlocks = emptySet()) }
    }

    fun dismissToast() {
        _state.update { it.copy(toast = null) }
    }

    // ------------------------------------------------------------------ lifecycle

    /** Called from DisposableEffect when the viewer leaves composition. */
    fun onLeaving() {
        prefetchJob?.cancel()
        saveProgressNow()
        coordinator.setActivity(if (tts.snapshot.value.isActive) UserActivity.TTS_PLAYBACK else UserActivity.IDLE)
    }

    override fun onCleared() {
        saveProgressNow()
        progressUpdates.close()
        handle?.let { h -> releaseScope.launch { runCatching { sessionManager.release(h) } } }
        handle = null
        coordinator.setActivity(if (tts.snapshot.value.isActive) UserActivity.TTS_PLAYBACK else UserActivity.IDLE)
        super.onCleared()
    }
}
