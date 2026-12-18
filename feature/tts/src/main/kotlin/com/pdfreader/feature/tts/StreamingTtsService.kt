package com.pdfreader.feature.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground playback service for the direct streaming TextToSpeech backend (approach A).
 * The default buffered backend uses Media3's PdfPlaybackService with a MediaSession; this
 * service provides the equivalent keep-alive guarantee and transport notification for the
 * streaming backend without a media player.
 */
@AndroidEntryPoint
class StreamingTtsService : Service() {

    @Inject
    lateinit var controller: TtsController

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val collecting = MutableStateFlow(false)
    private var foregroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            ACTION_START -> ensureForeground()
            null -> Unit
            else -> {
                ensureForeground()
                controller.handleServiceAction(action)
            }
        }
        if (collecting.compareAndSet(expect = false, update = true)) {
            scope.launch {
                controller.state.collect { st ->
                    when (st.status) {
                        TtsPlaybackStatus.IDLE, TtsPlaybackStatus.ERROR, TtsPlaybackStatus.COMPLETED -> {
                            if (foregroundStarted) {
                                stopForeground(STOP_FOREGROUND_REMOVE)
                                foregroundStarted = false
                            }
                            stopSelf()
                        }
                        else -> {
                            if (foregroundStarted) {
                                notificationManager().notify(NOTIFICATION_ID, buildNotification())
                            }
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureForeground() {
        if (!foregroundStarted) {
            startForeground(NOTIFICATION_ID, buildNotification())
            foregroundStarted = true
        } else {
            notificationManager().notify(NOTIFICATION_ID, buildNotification())
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Reading aloud (streaming)",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Playback controls for the direct streaming text-to-speech engine"
                setShowBadge(false)
            }
            notificationManager().createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val st = controller.state.value
        val line = st.currentChunk?.displayText?.take(140) ?: "Preparing speech…"
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        val contentIntent = PendingIntent.getActivity(
            this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun actionIntent(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
            this,
            requestCode,
            Intent(this, StreamingTtsService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val playing = st.status == TtsPlaybackStatus.PLAYING || st.status == TtsPlaybackStatus.PREPARING
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(st.documentTitle ?: "PDF Reader")
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line))
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(android.R.drawable.ic_media_previous, "Previous", actionIntent(ACTION_PREVIOUS, 1))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Resume",
                actionIntent(if (playing) ACTION_PAUSE else ACTION_RESUME, 2),
            )
            .addAction(android.R.drawable.ic_media_next, "Next", actionIntent(ACTION_NEXT, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", actionIntent(ACTION_STOP, 4))
            .build()
    }

    companion object {
        const val ACTION_START = "com.pdfreader.tts.streaming.START"
        const val ACTION_PAUSE = "com.pdfreader.tts.streaming.PAUSE"
        const val ACTION_RESUME = "com.pdfreader.tts.streaming.RESUME"
        const val ACTION_STOP = "com.pdfreader.tts.streaming.STOP"
        const val ACTION_NEXT = "com.pdfreader.tts.streaming.NEXT"
        const val ACTION_PREVIOUS = "com.pdfreader.tts.streaming.PREVIOUS"
        private const val CHANNEL_ID = "tts_streaming_playback"
        private const val NOTIFICATION_ID = 4202

        fun start(context: Context) {
            val intent = Intent(context, StreamingTtsService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
