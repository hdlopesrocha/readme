package com.pdfreader.core.media

import kotlinx.coroutines.flow.StateFlow

/** One item in the playback queue: a synthesised audio file identified by a stable media id. */
data class PlaybackItem(
    val mediaId: String,
    val uri: String,
    val title: String = "",
    val subtitle: String = "",
)

enum class PlaybackStatus { IDLE, BUFFERING, READY, ENDED }

data class PlaybackSnapshot(
    val connected: Boolean = false,
    val currentMediaId: String? = null,
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val speed: Float = 1.0f,
    val mediaItemCount: Int = 0,
    val error: String? = null,
)

/**
 * Transport abstraction used by the TTS controller. The production implementation drives
 * Media3 through a MediaController connected to [PdfPlaybackService]; tests provide fakes.
 */
interface PlaybackConnection {
    val snapshot: StateFlow<PlaybackSnapshot>

    /** Connects to the playback service. Returns false if the service cannot be reached. */
    suspend fun connect(): Boolean

    fun setPlaylist(items: List<PlaybackItem>, startMediaId: String?, startPositionMs: Long, playWhenReady: Boolean)
    fun append(items: List<PlaybackItem>)
    fun removeBefore(mediaId: String)
    fun play()
    fun pause()
    fun stop()
    fun seekTo(mediaId: String, positionMs: Long)
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
    fun clearError()
    fun release()
}
