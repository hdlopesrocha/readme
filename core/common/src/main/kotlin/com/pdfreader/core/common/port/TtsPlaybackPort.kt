package com.pdfreader.core.common.port

import com.pdfreader.core.common.model.HighlightBox
import kotlinx.coroutines.flow.StateFlow

enum class TtsPortStatus { IDLE, PREPARING, PLAYING, PAUSED, COMPLETED, ERROR }

enum class TtsPortBackend { BUFFERED_MEDIA3, STREAMING_TTS }

/** UI-facing snapshot of TTS playback, exposed through a core port so features stay decoupled. */
data class TtsPlayerSnapshot(
    val status: TtsPortStatus = TtsPortStatus.IDLE,
    val documentId: String? = null,
    val documentTitle: String? = null,
    val chunkId: String? = null,
    val chunkText: String? = null,
    val chunkOrdinal: Int = 0,
    val pageIndex: Int? = null,
    val blockId: String? = null,
    val sectionId: String? = null,
    val textOffset: Int? = null,
    val sentenceIndex: Int = 0,
    val languageTag: String? = null,
    val voiceName: String? = null,
    val backend: TtsPortBackend = TtsPortBackend.BUFFERED_MEDIA3,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val isPlaying: Boolean = false,
    val preparedAhead: Int = 0,
    val errorKind: ErrorKind? = null,
    val errorMessage: String? = null,
    val sleepTimerEndsAt: Long? = null,
) {
    val isActive: Boolean get() = status == TtsPortStatus.PLAYING || status == TtsPortStatus.PREPARING || status == TtsPortStatus.PAUSED
}

/** The text range currently being spoken, with PDF coordinates. */
data class TtsHighlight(
    val documentId: String,
    val chunkId: String,
    val pageIndex: Int,
    val blockId: String,
    val sectionId: String?,
    val sentenceIndex: Int,
    val displayStart: Int,
    val displayEnd: Int,
    val bounds: List<HighlightBox>,
    val precise: Boolean,
)

/**
 * Control port for text-to-speech playback consumed by the viewer and other features.
 * Implemented by the TTS module; no caller depends on the TTS module directly.
 */
interface TtsPlaybackPort {
    val snapshot: StateFlow<TtsPlayerSnapshot>
    val highlight: StateFlow<TtsHighlight?>

    fun play(documentId: String, pageIndex: Int = 0)
    fun seekToPage(documentId: String, pageIndex: Int)
    fun playFromBlock(documentId: String, pageIndex: Int, blockId: String)
    fun pause()
    fun resume()
    fun togglePlayPause()
    fun stop()
    fun nextChunk()
    fun previousChunk()
    fun nextParagraph()
    fun previousParagraph()
    fun nextSection()
    fun previousSection()
    fun seekBy(deltaMs: Long)
    fun setSpeed(speed: Float)
    fun setSleepTimer(minutes: Int)
    fun clearError()
}
