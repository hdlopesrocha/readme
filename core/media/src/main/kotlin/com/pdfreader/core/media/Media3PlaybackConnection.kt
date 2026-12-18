package com.pdfreader.core.media

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * PlaybackConnection implementation over a Media3 MediaController connected to
 * [PdfPlaybackService]. All player commands are marshalled onto the main looper, which is
 * the thread Media3 controllers require.
 */
@Singleton
class Media3PlaybackConnection @Inject constructor(
    @ApplicationContext private val context: Context,
) : PlaybackConnection {

    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        private const val TAG = "Media3Playback"
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            android.util.Log.e(TAG, "player error ${error.errorCodeName}: ${error.message}", error)
            _snapshot.update {
                it.copy(error = "${error.errorCodeName}: ${error.message ?: "Playback error"}")
            }
        }
    }

    init {
        scope.launch {
            while (isActive) {
                val c = controller
                if (c != null && c.isPlaying) publish(c)
                delay(250)
            }
        }
    }

    private fun publish(p: Player) {
        val status = when (p.playbackState) {
            Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
            Player.STATE_READY -> PlaybackStatus.READY
            Player.STATE_ENDED -> PlaybackStatus.ENDED
            else -> PlaybackStatus.IDLE
        }
        val duration = p.duration
        android.util.Log.d(
            TAG,
            "publish state=${p.playbackState} playWhenReady=${p.playWhenReady} isPlaying=${p.isPlaying} pos=${p.currentPosition} dur=$duration id=${p.currentMediaItem?.mediaId}",
        )
        _snapshot.update { prev ->
            prev.copy(
                connected = true,
                currentMediaId = p.currentMediaItem?.mediaId,
                currentIndex = p.currentMediaItemIndex.coerceAtLeast(0),
                positionMs = p.currentPosition.coerceAtLeast(0L),
                durationMs = if (duration > 0L && duration != C.TIME_UNSET) duration else 0L,
                isPlaying = p.isPlaying,
                status = status,
                speed = p.playbackParameters.speed,
                mediaItemCount = p.mediaItemCount,
            )
        }
    }

    override suspend fun connect(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (controller != null) return@withContext true
        suspendCancellableCoroutine { cont ->
            val token = SessionToken(context, ComponentName(context, PdfPlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    try {
                        val c = future.get()
                        controller = c
                        c.addListener(listener)
                        publish(c)
                        if (cont.isActive) cont.resume(true)
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                MoreExecutors.directExecutor(),
            )
            cont.invokeOnCancellation {
                if (controller == null) runCatching { MediaController.releaseFuture(future) }
            }
        }
    }

    private fun onMain(block: (MediaController) -> Unit) {
        val runnable = Runnable {
            val c = controller ?: return@Runnable
            runCatching { block(c) }.onFailure { t ->
                _snapshot.update { it.copy(error = t.message ?: "Playback command failed") }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) runnable.run() else mainHandler.post(runnable)
    }

    private fun toMediaItem(item: PlaybackItem): MediaItem = MediaItem.Builder()
        .setUri(item.uri)
        .setMediaId(item.mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.title)
                .setArtist(item.subtitle)
                .build(),
        )
        .build()

    override fun setPlaylist(
        items: List<PlaybackItem>,
        startMediaId: String?,
        startPositionMs: Long,
        playWhenReady: Boolean,
    ) {
        _snapshot.update { it.copy(error = null) }
        onMain { c ->
            if (items.isEmpty()) {
                c.stop()
                c.clearMediaItems()
                return@onMain
            }
            val mediaItems = items.map(::toMediaItem)
            val requested = items.indexOfFirst { it.mediaId == startMediaId }
            val startIndex = if (requested >= 0) requested else 0
            c.setMediaItems(mediaItems, startIndex, startPositionMs.coerceAtLeast(0L))
            c.prepare()
            if (playWhenReady) c.play() else c.pause()
        }
    }

    override fun append(items: List<PlaybackItem>) {
        if (items.isEmpty()) return
        onMain { c ->
            val wasEnded = c.playbackState == Player.STATE_ENDED
            val oldCount = c.mediaItemCount
            c.addMediaItems(items.map(::toMediaItem))
            if (wasEnded && oldCount > 0) {
                c.seekTo(oldCount, 0L)
                c.play()
            }
        }
    }

    override fun removeBefore(mediaId: String) {
        onMain { c ->
            var index = -1
            for (i in 0 until c.mediaItemCount) {
                if (c.getMediaItemAt(i).mediaId == mediaId) {
                    index = i
                    break
                }
            }
            if (index > 0) c.removeMediaItems(0, index)
        }
    }

    override fun play() {
        _snapshot.update { it.copy(error = null) }
        onMain { it.play() }
    }

    override fun pause() = onMain { it.pause() }

    override fun stop() = onMain {
        it.stop()
        it.clearMediaItems()
    }

    override fun seekTo(mediaId: String, positionMs: Long) = onMain { c ->
        for (i in 0 until c.mediaItemCount) {
            if (c.getMediaItemAt(i).mediaId == mediaId) {
                c.seekTo(i, positionMs.coerceAtLeast(0L))
                return@onMain
            }
        }
    }

    override fun seekTo(positionMs: Long) = onMain { it.seekTo(positionMs.coerceAtLeast(0L)) }

    override fun setSpeed(speed: Float) = onMain { it.setPlaybackSpeed(speed.coerceIn(0.5f, 2.5f)) }

    override fun clearError() {
        _snapshot.update { it.copy(error = null) }
    }

    override fun release() {
        mainHandler.post {
            runCatching {
                controller?.let {
                    it.removeListener(listener)
                    it.release()
                }
            }
            controller = null
            controllerFuture?.let { runCatching { MediaController.releaseFuture(it) } }
            controllerFuture = null
            _snapshot.value = PlaybackSnapshot()
        }
    }
}
