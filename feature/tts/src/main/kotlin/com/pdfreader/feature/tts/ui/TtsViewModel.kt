package com.pdfreader.feature.tts.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.BookmarkKind
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.TtsProgress
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import com.pdfreader.feature.tts.TtsController
import com.pdfreader.feature.tts.TtsUiState
import com.pdfreader.feature.tts.engine.TtsEngineManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class AudioDocumentItem(
    val document: Document,
    val ttsProgress: TtsProgress?,
    val readingPage: Int?,
)

data class AudioUiState(
    val playback: TtsUiState = TtsUiState(),
    val items: List<AudioDocumentItem> = emptyList(),
    val loading: Boolean = true,
    val engineAvailable: Boolean? = null,
    val voiceCount: Int = 0,
    val bookmarkSaved: Boolean = false,
)

@HiltViewModel
class TtsViewModel @Inject constructor(
    private val controller: TtsController,
    private val documentRepository: DocumentRepository,
    private val ttsProgressRepository: TtsProgressRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val engineManager: TtsEngineManager,
) : ViewModel() {

    private val engineInfo = MutableStateFlow<Pair<Boolean?, Int>>(null to 0)
    private val bookmarkSaved = MutableStateFlow(false)

    val state: StateFlow<AudioUiState> = combine(
        controller.state,
        documentRepository.observeRecents(20),
        ttsProgressRepository.observeAll(),
        combine(readingProgressRepository.observeAllProgress(), engineInfo, bookmarkSaved) { reading, engine, saved ->
            Triple(reading.associateBy { it.documentId }, engine, saved)
        },
    ) { playback, recents, ttsProgress, extra ->
        val (readingMap, engine, saved) = extra
        val ttsMap = ttsProgress.associateBy { it.documentId }
        AudioUiState(
            playback = playback,
            items = recents.map { doc -> AudioDocumentItem(doc, ttsMap[doc.id], readingMap[doc.id]?.pageIndex) },
            loading = false,
            engineAvailable = engine.first,
            voiceCount = engine.second,
            bookmarkSaved = saved,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AudioUiState())

    init {
        viewModelScope.launch {
            val ok = engineManager.isAvailable()
            val voices = if (ok) engineManager.refreshVoices() else emptyList()
            engineInfo.value = ok to voices.size
        }
    }

    fun refreshEngine() {
        viewModelScope.launch {
            val ok = engineManager.isAvailable()
            val voices = if (ok) engineManager.refreshVoices() else emptyList()
            engineInfo.value = ok to voices.size
        }
    }

    fun play(documentId: String) = controller.playFrom(documentId)
    fun togglePlayPause() = controller.togglePlayPause()
    fun pause() = controller.pause()
    fun resume() = controller.resume()
    fun stop() = controller.stop()
    fun nextChunk() = controller.nextChunk()
    fun previousChunk() = controller.previousChunk()
    fun nextParagraph() = controller.nextParagraph()
    fun previousParagraph() = controller.previousParagraph()
    fun nextSection() = controller.nextSection()
    fun previousSection() = controller.previousSection()
    fun seekBy(deltaMs: Long) = controller.seekBy(deltaMs)
    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun setSleepTimer(minutes: Int) = controller.setSleepTimer(minutes)
    fun clearError() = controller.clearError()

    /** Bookmarks the passage currently being spoken (TTS passage bookmark). */
    fun bookmarkCurrentPassage() {
        val p = controller.snapshot.value
        val documentId = p.documentId ?: return
        val chunkId = p.chunkId ?: return
        val chunk = p.chunkText ?: return
        val label = chunk.take(60).trim().ifEmpty { "Passage" }
        val bookmark = Bookmark(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            pageIndex = p.pageIndex ?: 0,
            sectionId = p.sectionId,
            blockId = p.blockId,
            textOffset = p.textOffset,
            kind = BookmarkKind.TTS_PASSAGE,
            label = label,
            snippet = chunk.take(180),
            chunkOrdinal = p.chunkOrdinal,
            sentenceIndex = p.sentenceIndex,
            createdAt = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            runCatching { bookmarkRepository.upsert(bookmark) }
                .onSuccess {
                    bookmarkSaved.value = true
                    kotlinx.coroutines.delay(2_000)
                    bookmarkSaved.value = false
                }
        }
    }
}
