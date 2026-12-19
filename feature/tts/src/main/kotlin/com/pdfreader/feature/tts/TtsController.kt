package com.pdfreader.feature.tts

import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import com.pdfreader.core.common.metrics.PerformanceMetrics
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.HighlightBox
import com.pdfreader.core.common.model.PreparedChunk
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.model.ProcessingLane
import com.pdfreader.core.common.model.SpeechChunk
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.SpokenRange
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsAnchor
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.common.model.TtsProgress
import com.pdfreader.core.common.model.TtsVoiceInfo
import com.pdfreader.core.common.model.UserActivity
import com.pdfreader.core.common.model.VoiceAvailability
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.port.AppLogger
import com.pdfreader.core.common.port.DocumentTextProvider
import com.pdfreader.core.common.port.ErrorKind
import com.pdfreader.core.common.port.TtsHighlight
import com.pdfreader.core.common.port.TtsPlaybackPort
import com.pdfreader.core.common.port.TtsPlayerSnapshot
import com.pdfreader.core.common.port.TtsPortBackend
import com.pdfreader.core.common.port.TtsPortStatus
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import com.pdfreader.core.filesystem.TtsAudioCache
import com.pdfreader.core.media.PlaybackConnection
import com.pdfreader.core.media.PlaybackItem
import com.pdfreader.core.media.PlaybackSnapshot
import com.pdfreader.core.media.PlaybackStatus
import com.pdfreader.feature.tts.engine.AndroidTtsEngine
import com.pdfreader.feature.tts.engine.StreamingCallbacks
import com.pdfreader.feature.tts.engine.SynthesisException
import com.pdfreader.feature.tts.engine.TtsEngineException
import com.pdfreader.feature.tts.engine.TtsEngineManager
import com.pdfreader.feature.tts.text.ChunkSourceBlock
import com.pdfreader.feature.tts.text.LanguageResolver
import com.pdfreader.feature.tts.text.TextChunker
import com.pdfreader.core.common.voice.VoiceResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the text-to-speech pipeline. A session streams chunks from [DocumentTextProvider]
 * through a bounded synthesis buffer into either the Media3 playback service (default,
 * buffered WAV files) or the direct streaming TextToSpeech engine. Only the current and a
 * bounded number of upcoming chunks are ever prepared.
 */
@Singleton
class TtsController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val textProvider: DocumentTextProvider,
    private val documentRepository: DocumentRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val contentRepository: DocumentContentRepository,
    private val preferences: PreferencesRepository,
    private val ttsProgressRepository: TtsProgressRepository,
    private val engineManager: TtsEngineManager,
    private val engine: AndroidTtsEngine,
    private val synthesizer: FileTtsSynthesizer,
    private val playback: PlaybackConnection,
    private val audioCache: TtsAudioCache,
    private val coordinator: ProcessingCoordinator,
    private val logger: AppLogger,
) : TtsPlaybackPort {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TtsUiState())
    val state: StateFlow<TtsUiState> = _state.asStateFlow()
    private val _spokenRange = MutableStateFlow<SpokenRange?>(null)
    val spokenRange: StateFlow<SpokenRange?> = _spokenRange.asStateFlow()

    override val snapshot: StateFlow<TtsPlayerSnapshot> = combine(_state, _spokenRange) { st, range ->
        val chunk = st.currentChunk
        val firstSpan = chunk?.spans?.firstOrNull()
        TtsPlayerSnapshot(
            status = when (st.status) {
                TtsPlaybackStatus.IDLE -> TtsPortStatus.IDLE
                TtsPlaybackStatus.PREPARING -> TtsPortStatus.PREPARING
                TtsPlaybackStatus.PLAYING -> TtsPortStatus.PLAYING
                TtsPlaybackStatus.PAUSED -> TtsPortStatus.PAUSED
                TtsPlaybackStatus.COMPLETED -> TtsPortStatus.COMPLETED
                TtsPlaybackStatus.ERROR -> TtsPortStatus.ERROR
            },
            documentId = st.documentId,
            documentTitle = st.documentTitle,
            chunkId = chunk?.id,
            chunkText = chunk?.displayText,
            chunkOrdinal = chunk?.ordinal ?: 0,
            pageIndex = firstSpan?.pageIndex ?: range?.pageIndex,
            blockId = firstSpan?.blockId ?: range?.blockId,
            sectionId = chunk?.sectionId,
            textOffset = firstSpan?.startOffset,
            sentenceIndex = st.currentSentenceIndex,
            languageTag = st.language?.tag,
            voiceName = st.voiceName,
            backend = if (st.backend == TtsBackendType.STREAMING_TTS) TtsPortBackend.STREAMING_TTS else TtsPortBackend.BUFFERED_MEDIA3,
            positionMs = st.positionMs,
            durationMs = st.durationMs,
            speed = st.speed,
            isPlaying = st.isPlaying,
            preparedAhead = st.preparedAhead,
            errorKind = st.error?.kind,
            errorMessage = st.error?.message,
            sleepTimerEndsAt = st.sleepTimerEndsAt,
        )
    }.stateIn(scope, SharingStarted.Eagerly, TtsPlayerSnapshot())

    override val highlight: StateFlow<TtsHighlight?> = _spokenRange.map { r ->
        r?.let {
            TtsHighlight(
                documentId = it.documentId,
                chunkId = it.chunkId,
                pageIndex = it.pageIndex,
                blockId = it.blockId,
                sectionId = it.sectionId,
                sentenceIndex = it.sentenceIndex,
                displayStart = it.displayStart,
                displayEnd = it.displayEnd,
                bounds = it.bounds,
                precise = it.precise,
            )
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val chunkFactory = ChunkStreamFactory(textProvider) { docId, sectionId ->
        contentRepository.getBlocksForSection(docId, sectionId, 8)
    }

    private var sessionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sessionDoc: Document? = null
    private var sessionId: String? = null
    private var sessionBackend: TtsBackendType = TtsBackendType.BUFFERED_MEDIA3
    private var sessionActive = false
    private var sessionAnchor: TtsAnchor? = null

    // Buffered session bookkeeping (main thread only).
    private val sessionChunks = LinkedHashMap<String, SpeechChunk>()
    private val chunkDurations = HashMap<String, Long>()
    private val chunkFiles = HashMap<String, File>()
    private val chunkVoices = HashMap<String, TtsVoiceInfo?>()
    private var currentMediaId: String? = null
    private var userPaused = false
    private var feederDone = false
    private var playlistStarted = false
    private var completionHandled = false
    private var sessionStartedNanos = 0L
    private var firstAudioRecorded = false

    init {
        scope.launch {
            playback.snapshot.collect { snap ->
                if (sessionActive && sessionBackend == TtsBackendType.BUFFERED_MEDIA3) onBufferedSnapshot(snap)
            }
        }
        scope.launch {
            preferences.preferences.collect { p ->
                _state.update { s ->
                    s.copy(
                        speed = s.speed.takeIf { s.isActive } ?: p.ttsSpeed,
                        backend = if (s.isActive) s.backend else p.ttsBackend,
                        autoContinue = p.autoContinue,
                        lookahead = p.chunkLookahead,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ public controls

    fun playFrom(documentId: String, anchor: TtsAnchor? = null) {
        scope.launch {
            val doc = documentRepository.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(status = TtsPlaybackStatus.ERROR, error = TtsError(ErrorKind.FILE_NOT_FOUND, "Document not found")) }
                return@launch
            }
            if (!doc.accessible) {
                _state.update {
                    it.copy(
                        status = TtsPlaybackStatus.ERROR, documentId = doc.id, documentTitle = doc.displayName,
                        error = TtsError(ErrorKind.FILE_INACCESSIBLE, "This document is no longer accessible."),
                    )
                }
                return@launch
            }
            val prefs = preferences.preferences.first()
            launchSession(doc, anchor ?: resolveSavedAnchor(documentId), prefs)
        }
    }

    override fun play(documentId: String, pageIndex: Int) {
        seekToPage(documentId, pageIndex)
    }

    override fun seekToPage(documentId: String, pageIndex: Int) {
        playFrom(documentId, TtsAnchor(pageIndex.coerceAtLeast(0)))
    }

    override fun playFromBlock(documentId: String, pageIndex: Int, blockId: String) {
        playFrom(documentId, TtsAnchor(pageIndex = pageIndex, blockId = blockId, textOffset = 0))
    }

    override fun pause() {
        if (!sessionActive) return
        userPaused = true
        if (sessionBackend == TtsBackendType.BUFFERED_MEDIA3) {
            playback.pause()
        } else {
            scope.launch { runCatching { engine.stopSpeaking() } }
        }
        _state.update { it.copy(status = TtsPlaybackStatus.PAUSED, isPlaying = false) }
    }

    override fun resume() {
        val doc = sessionDoc ?: return
        if (!sessionActive) return
        if (sessionBackend == TtsBackendType.BUFFERED_MEDIA3) {
            userPaused = false
            playback.play()
            _state.update { it.copy(status = TtsPlaybackStatus.PLAYING, isPlaying = true, error = null) }
        } else {
            val anchor = _state.value.currentChunk?.let { anchorOf(it) } ?: sessionAnchor ?: return
            scope.launch { launchSession(doc, anchor, preferences.preferences.first()) }
        }
    }

    override fun togglePlayPause() {
        when (_state.value.status) {
            TtsPlaybackStatus.PLAYING, TtsPlaybackStatus.PREPARING -> pause()
            TtsPlaybackStatus.PAUSED -> resume()
            TtsPlaybackStatus.ERROR, TtsPlaybackStatus.IDLE, TtsPlaybackStatus.COMPLETED -> {
                val docId = _state.value.documentId ?: return
                playFrom(docId, null)
            }
        }
    }

    override fun stop() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        cancelSession(deleteAudio = true)
        sessionDoc = null
        sessionId = null
        sessionAnchor = null
        coordinator.setActivity(UserActivity.IDLE)
        _state.update {
            TtsUiState(
                speed = it.speed, backend = it.backend, autoContinue = it.autoContinue, lookahead = it.lookahead,
            )
        }
        stopStreamingService()
    }

    override fun nextChunk() = jump(1, NavGranularity.CHUNK)
    override fun previousChunk() = jump(-1, NavGranularity.CHUNK)
    override fun nextParagraph() = jump(1, NavGranularity.PARAGRAPH)
    override fun previousParagraph() = jump(-1, NavGranularity.PARAGRAPH)
    override fun nextSection() = jump(1, NavGranularity.SECTION)
    override fun previousSection() = jump(-1, NavGranularity.SECTION)

    override fun seekBy(deltaMs: Long) {
        val doc = sessionDoc ?: return
        val chunk = _state.value.currentChunk ?: return
        if (sessionBackend != TtsBackendType.BUFFERED_MEDIA3) {
            scope.launch {
                val prefs = preferences.preferences.first()
                if (deltaMs < 0) {
                    val pc = runCatching { textProvider.pageCount(doc.id) }.getOrDefault(doc.pageCount ?: 0)
                    findAdjacentAnchor(doc.id, pc, chunk, -1, NavGranularity.CHUNK)?.let { launchSession(doc, it, prefs) }
                } else {
                    val anchor = chunk.sentences.getOrNull((_state.value.currentSentenceIndex + 1).coerceAtMost(chunk.sentences.lastIndex.coerceAtLeast(0)))?.let {
                        TtsAnchor(it.pageIndex, it.blockId, it.blockStartOffset)
                    } ?: anchorOf(chunk)
                    launchSession(doc, anchor, prefs)
                }
            }
            return
        }
        val st = _state.value
        val duration = st.durationMs
        val target = st.positionMs + deltaMs
        if (target in 0..(duration - 250).coerceAtLeast(-1)) {
            playback.seekTo(chunk.id, target)
        } else {
            scope.launch {
                val prefs = preferences.preferences.first()
                val direction = if (deltaMs > 0) 1 else -1
                val pc = runCatching { textProvider.pageCount(doc.id) }.getOrDefault(doc.pageCount ?: 0)
                val anchor = findAdjacentAnchor(doc.id, pc, chunk, direction, NavGranularity.CHUNK) ?: return@launch
                val offset = if (deltaMs > 0) (target - duration).coerceAtLeast(0) else 0L
                launchSession(doc, anchor, prefs, startOffsetMs = offset)
            }
        }
    }

    override fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        scope.launch {
            runCatching { preferences.setTtsSpeed(clamped) }
            if (sessionActive) {
                if (sessionBackend == TtsBackendType.BUFFERED_MEDIA3) playback.setSpeed(clamped) else engine.setSpeechRate(clamped)
            }
            _state.update { it.copy(speed = clamped) }
        }
    }

    override fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerEndsAt = null) }
            return
        }
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        _state.update { it.copy(sleepTimerEndsAt = endsAt) }
        sleepTimerJob = scope.launch {
            delay(minutes * 60_000L)
            _state.update { it.copy(sleepTimerEndsAt = null) }
            pause()
        }
    }

    override fun clearError() {
        _state.update { s ->
            s.copy(error = null, status = if (s.status == TtsPlaybackStatus.ERROR) TtsPlaybackStatus.IDLE else s.status)
        }
    }

    /** Called by the streaming foreground service notification actions. */
    fun handleServiceAction(action: String?) {
        when (action) {
            StreamingTtsService.ACTION_PAUSE -> pause()
            StreamingTtsService.ACTION_RESUME -> resume()
            StreamingTtsService.ACTION_STOP -> stop()
            StreamingTtsService.ACTION_NEXT -> nextChunk()
            StreamingTtsService.ACTION_PREVIOUS -> previousChunk()
        }
    }

    fun notifyStreamingServiceState() {
        // The service observes `state`; nothing to do here.
    }

    // ------------------------------------------------------------------ session lifecycle

    private suspend fun resolveSavedAnchor(documentId: String): TtsAnchor {
        val saved = runCatching { ttsProgressRepository.get(documentId) }.getOrNull()
        if (saved != null && saved.blockId != null) {
            return TtsAnchor(saved.pageIndex, saved.blockId, saved.textOffset, saved.chunkOrdinal)
        }
        val page = runCatching { readingProgressRepository.getProgress(documentId) }.getOrNull()?.pageIndex ?: 0
        return TtsAnchor(page.coerceAtLeast(0))
    }

    private suspend fun launchSession(doc: Document, anchor: TtsAnchor, prefs: com.pdfreader.core.common.model.UserPreferences, startOffsetMs: Long = 0L) {
        cancelSession(deleteAudio = true)
        sessionDoc = doc
        sessionAnchor = anchor
        val sid = UUID.randomUUID().toString().take(8)
        sessionId = sid
        sessionBackend = prefs.ttsBackend
        sessionActive = true
        userPaused = false
        feederDone = false
        playlistStarted = false
        completionHandled = false
        currentMediaId = null
        sessionChunks.clear()
        chunkDurations.clear()
        chunkFiles.clear()
        chunkVoices.clear()
        sessionStartedNanos = System.nanoTime()
        firstAudioRecorded = false
        coordinator.setActivity(UserActivity.TTS_PLAYBACK)
        runCatching { documentRepository.markOpened(doc.id) }
        _spokenRange.value = null
        _state.update {
            it.copy(
                status = TtsPlaybackStatus.PREPARING,
                documentId = doc.id,
                documentTitle = doc.title ?: doc.displayName,
                backend = prefs.ttsBackend,
                currentChunk = null,
                currentSentenceIndex = 0,
                positionMs = 0L,
                durationMs = 0L,
                isPlaying = false,
                error = null,
                speed = prefs.ttsSpeed,
                lookahead = prefs.chunkLookahead,
                autoContinue = prefs.autoContinue,
                preparedAhead = 0,
                language = null,
                voiceName = null,
                voiceGender = VoiceGender.UNKNOWN,
                firstAudioLatencyMs = null,
                chunksSpoken = 0L,
                queueExhausted = false,
            )
        }
        val englishVariant: suspend () -> SpeechLanguage = { preferences.preferences.first().englishVariant }
        val flow = chunkFactory.chunkFlow(doc.id, anchor, englishVariant)
        val job = scope.launch {
            try {
                if (prefs.ttsBackend == TtsBackendType.STREAMING_TTS) {
                    runStreamingSession(doc, sid, flow, prefs)
                } else {
                    runBufferedSession(doc, sid, flow, prefs, startOffsetMs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: VoiceUnavailableException) {
                failSession(TtsError(ErrorKind.VOICE_UNAVAILABLE, e.message ?: "Voice unavailable", e.language, e.availability))
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                failSession(TtsError(ErrorKind.SYNTHESIS_FAILED, e.message ?: "Speech synthesis timed out"))
            } catch (e: TtsEngineException) {
                failSession(TtsError(ErrorKind.TTS_ENGINE_UNAVAILABLE, e.message ?: "The text-to-speech engine is unavailable"))
            } catch (e: SynthesisException) {
                failSession(TtsError(ErrorKind.SYNTHESIS_FAILED, e.message ?: "Speech synthesis failed"))
            } catch (e: Throwable) {
                logger.w(TAG, "TTS session failed", e)
                failSession(TtsError(ErrorKind.UNKNOWN, e.message ?: "Playback failed"))
            }
        }
        sessionJob = job
    }

    private fun cancelSession(deleteAudio: Boolean) {
        sessionActive = false
        sessionJob?.cancel()
        sessionJob = null
        feederDone = false
        userPaused = false
        playlistStarted = false
        currentMediaId = null
        val sid = sessionId
        _spokenRange.value = null
        sessionChunks.clear()
        chunkDurations.clear()
        chunkFiles.clear()
        chunkVoices.clear()
        runCatching { playback.stop() }
        if (sessionBackend == TtsBackendType.STREAMING_TTS) {
            engine.setStreamingCallbacks(null)
            scope.launch { runCatching { engine.stopSpeaking() } }
        }
        if (deleteAudio && sid != null) audioCache.deleteSession(sid)
    }

    private fun failSession(error: TtsError) {
        if (!sessionActive && _state.value.status == TtsPlaybackStatus.ERROR) return
        sessionActive = false
        sessionJob?.cancel()
        sessionJob = null
        feederDone = false
        userPaused = false
        playlistStarted = false
        currentMediaId = null
        val sid = sessionId
        _spokenRange.value = null
        sessionChunks.clear()
        chunkDurations.clear()
        chunkFiles.clear()
        chunkVoices.clear()
        _state.update {
            it.copy(
                status = TtsPlaybackStatus.ERROR, isPlaying = false, error = error, currentChunk = null,
                preparedAhead = 0,
            )
        }
        coordinator.setActivity(UserActivity.IDLE)
        scope.launch { runCatching { playback.stop() } }
        if (sessionBackend == TtsBackendType.STREAMING_TTS) {
            engine.setStreamingCallbacks(null)
            scope.launch { runCatching { engine.stopSpeaking() } }
        }
        if (sid != null) audioCache.deleteSession(sid)
        stopStreamingService()
    }

    // ------------------------------------------------------------------ buffered backend (B)

    private suspend fun runBufferedSession(
        doc: Document,
        sessionId: String,
        chunkFlow: kotlinx.coroutines.flow.Flow<SpeechChunk>,
        prefs: com.pdfreader.core.common.model.UserPreferences,
        startOffsetMs: Long,
    ) {
        if (!playback.connect()) throw TtsEngineException("The playback service is unavailable")
        playback.clearError()
        playback.stop()
        playback.setSpeed(prefs.ttsSpeed)
        val initialVoices = engineManager.voices()
        if (initialVoices.isEmpty()) throw TtsEngineException("No text-to-speech voices are available on this device")
        val lookahead = prefs.chunkLookahead.coerceIn(2, 6)
        val buffer = Channel<PreparedChunk>(capacity = lookahead)

        coroutineScope {
            val producer = launch(Dispatchers.Default) {
                try {
                    chunkFlow.collect { chunk ->
                        val latest = preferences.preferences.first()
                        val voices = engineManager.voices()
                        val resolved = VoiceResolver.resolve(
                            voices, chunk.language, latest.voiceFor(chunk.language), latest.genderFor(chunk.language),
                        )
                        val voice = resolved.voice
                        if (!resolved.isAvailable || voice == null) {
                            throw VoiceUnavailableException(chunk.language, resolved.availability)
                        }
                        val file = audioCache.fileFor(sessionId, chunk.ordinal)
                        val prepared = coordinator.run(Priority.P2, ProcessingLane.TTS) {
                            PerformanceMetrics.timedSuspend("tts_chunk_prepare_ms") {
                                val durationMs = synthesizer.synthesize(chunk, voice.name, sessionId, file)
                                PreparedChunk(chunk, file.absolutePath, durationMs, System.nanoTime())
                            }
                        }
                        // Attach the resolved voice for state display via a side map keyed by chunk id.
                        voiceByChunk[chunk.id] = voice
                        buffer.send(prepared)
                    }
                    buffer.close()
                } catch (e: CancellationException) {
                    buffer.close(e)
                    throw e
                } catch (e: Throwable) {
                    buffer.close(e)
                }
            }
            var first = true
            var firstOffset = startOffsetMs
            for (prepared in buffer) {
                val chunk = prepared.chunk
                val path = prepared.audioPath ?: continue
                if (!firstAudioRecorded) {
                    firstAudioRecorded = true
                    val latencyMs = (System.nanoTime() - sessionStartedNanos) / 1_000_000
                    PerformanceMetrics.record("tts_time_to_first_audio_ms", latencyMs)
                    _state.update { it.copy(firstAudioLatencyMs = latencyMs) }
                }
                val file = File(path)
                sessionChunks[chunk.id] = chunk
                chunkDurations[chunk.id] = prepared.durationMs
                chunkFiles[chunk.id] = file
                chunkVoices[chunk.id] = voiceByChunk.remove(chunk.id)
                val item = PlaybackItem(
                    mediaId = chunk.id,
                    uri = Uri.fromFile(file).toString(),
                    title = doc.title ?: doc.displayName,
                    subtitle = chunk.displayText.take(90),
                )
                if (first) {
                    first = false
                    playlistStarted = true
                    playback.setPlaylist(listOf(item), chunk.id, firstOffset, playWhenReady = !userPaused)
                } else {
                    playback.append(listOf(item))
                }
            }
            producer.join()
            if (!playlistStarted) {
                // Nothing speakable was produced.
                sessionActive = false
                _state.update { it.copy(status = TtsPlaybackStatus.COMPLETED, isPlaying = false, queueExhausted = true) }
                audioCache.deleteSession(sessionId)
                coordinator.setActivity(UserActivity.IDLE)
            } else {
                feederDone = true
                // The last chunk may already have ended before feederDone was set.
                val snap = playback.snapshot.value
                if (snap.status == PlaybackStatus.ENDED && !userPaused) {
                    handleCompletion(doc)
                }
            }
        }
    }

    private val voiceByChunk = java.util.concurrent.ConcurrentHashMap<String, TtsVoiceInfo?>()

    private fun onBufferedSnapshot(snap: PlaybackSnapshot) {
        if (!snap.connected) return
        val doc = sessionDoc ?: return
        val playbackError = snap.error
        if (playbackError != null) {
            if (_state.value.status != TtsPlaybackStatus.ERROR) {
                failSession(TtsError(ErrorKind.PLAYBACK_FAILED, playbackError))
            }
            return
        }
        val mediaId = snap.currentMediaId
        val chunk = mediaId?.let { sessionChunks[it] }
        if (chunk != null && mediaId != null) {
            if (currentMediaId != mediaId) onChunkCurrent(chunk, mediaId)
            val duration = chunkDurations[mediaId] ?: snap.durationMs
            val position = if (duration > 0) snap.positionMs.coerceIn(0, duration) else snap.positionMs.coerceAtLeast(0)
            val remaining = sessionChunks.keys.toList().let { keys ->
                val idx = keys.indexOf(mediaId)
                if (idx >= 0) keys.size - idx - 1 else 0
            }
            val status = when {
                _state.value.status == TtsPlaybackStatus.ERROR || _state.value.status == TtsPlaybackStatus.COMPLETED -> _state.value.status
                userPaused -> TtsPlaybackStatus.PAUSED
                snap.isPlaying -> TtsPlaybackStatus.PLAYING
                snap.status == PlaybackStatus.BUFFERING -> TtsPlaybackStatus.PREPARING
                else -> if (feederDone) TtsPlaybackStatus.PLAYING else TtsPlaybackStatus.PREPARING
            }
            _state.update {
                it.copy(
                    status = status,
                    isPlaying = snap.isPlaying && !userPaused,
                    positionMs = position,
                    durationMs = duration,
                    preparedAhead = remaining.coerceAtLeast(0),
                )
            }
            updateSentenceEstimate(chunk, position, duration)
        } else {
            _state.update { it.copy(isPlaying = snap.isPlaying && !userPaused) }
        }
        if (sessionActive && feederDone && playlistStarted && !completionHandled && snap.status == PlaybackStatus.ENDED && !userPaused) {
            scope.launch { handleCompletion(doc) }
        }
    }

    private fun onChunkCurrent(chunk: SpeechChunk, mediaId: String) {
        currentMediaId = mediaId
        val keys = sessionChunks.keys.toList()
        val idx = keys.indexOf(mediaId)
        if (idx > 0) {
            val before = keys.subList(0, idx).toList()
            playback.removeBefore(mediaId)
            for (key in before) {
                sessionChunks.remove(key)
                chunkDurations.remove(key)
                chunkVoices.remove(key)
                chunkFiles.remove(key)?.let { runCatching { it.delete() } }
                PerformanceMetrics.increment("tts_chunks_played")
            }
        }
        val first = chunk.spans.first()
        scope.launch {
            runCatching {
                ttsProgressRepository.save(
                    TtsProgress(
                        documentId = chunk.documentId,
                        chunkOrdinal = chunk.ordinal,
                        blockId = first.blockId,
                        pageIndex = chunk.pageIndex,
                        textOffset = first.startOffset,
                        sentenceIndex = 0,
                        snippet = chunk.displayText.take(160),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
        val voice = chunkVoices[mediaId]
        val firstSentence = chunk.sentences.firstOrNull()
        _spokenRange.value = firstSentence?.let {
            SpokenRange(
                documentId = chunk.documentId,
                chunkId = chunk.id,
                chunkOrdinal = chunk.ordinal,
                pageIndex = it.pageIndex,
                blockId = it.blockId,
                sectionId = chunk.sectionId,
                sentenceIndex = it.index,
                displayStart = it.displayStart,
                displayEnd = it.displayEnd,
                bounds = listOf(HighlightBox(it.pageIndex, it.bounds)),
                precise = false,
            )
        }
        _state.update {
            it.copy(
                currentChunk = chunk,
                currentSentenceIndex = firstSentence?.index ?: 0,
                language = chunk.language,
                voiceName = voice?.name,
                voiceGender = voice?.gender ?: VoiceGender.UNKNOWN,
                chunksSpoken = it.chunksSpoken + 1,
                queueExhausted = false,
            )
        }
    }

    private fun updateSentenceEstimate(chunk: SpeechChunk, positionMs: Long, durationMs: Long) {
        val sentences = chunk.sentences
        if (sentences.isEmpty()) return
        val total = sentences.sumOf { (it.speechEnd - it.speechStart).coerceAtLeast(1) }.coerceAtLeast(1)
        val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        val target = fraction * total
        var acc = 0f
        var chosen = sentences.last()
        for (s in sentences) {
            val len = (s.speechEnd - s.speechStart).coerceAtLeast(1).toFloat()
            if (target <= acc + len) {
                chosen = s
                break
            }
            acc += len
        }
        val range = SpokenRange(
            documentId = chunk.documentId,
            chunkId = chunk.id,
            chunkOrdinal = chunk.ordinal,
            pageIndex = chosen.pageIndex,
            blockId = chosen.blockId,
            sectionId = chunk.sectionId,
            sentenceIndex = chosen.index,
            displayStart = chosen.displayStart,
            displayEnd = chosen.displayEnd,
            bounds = listOf(HighlightBox(chosen.pageIndex, chosen.bounds)),
            precise = false,
        )
        if (_spokenRange.value != range) _spokenRange.value = range
        if (_state.value.currentSentenceIndex != chosen.index) {
            _state.update { it.copy(currentSentenceIndex = chosen.index) }
        }
    }

    // ------------------------------------------------------------------ streaming backend (A)

    private suspend fun runStreamingSession(
        doc: Document,
        sessionId: String,
        chunkFlow: kotlinx.coroutines.flow.Flow<SpeechChunk>,
        prefs: com.pdfreader.core.common.model.UserPreferences,
    ) {
        val initialVoices = engineManager.voices()
        if (initialVoices.isEmpty()) throw TtsEngineException("No text-to-speech voices are available on this device")
        startStreamingService()
        val channel = Channel<SpeechChunk>(capacity = 2)
        val utterances = HashMap<String, SpeechChunk>()
        val completions = HashMap<String, CompletableDeferred<Unit>>()
        var counter = 0
        var rootJob: Job? = null

        engine.setStreamingCallbacks(
            StreamingCallbacks(
                onStart = { id ->
                    val chunk = utterances[id] ?: return@StreamingCallbacks
                    scope.launch {
                        val first = chunk.spans.first()
                        val voice = runCatching {
                            val current = preferences.preferences.first()
                            VoiceResolver.resolve(engineManager.voices(), chunk.language, current.voiceFor(chunk.language), current.genderFor(chunk.language)).voice
                        }.getOrNull()
                        runCatching {
                            ttsProgressRepository.save(
                                TtsProgress(doc.id, chunk.ordinal, first.blockId, chunk.pageIndex, first.startOffset, 0, chunk.displayText.take(160), System.currentTimeMillis()),
                            )
                        }
                        val firstSentence = chunk.sentences.firstOrNull()
                        _spokenRange.value = firstSentence?.let {
                            SpokenRange(doc.id, chunk.id, chunk.ordinal, it.pageIndex, it.blockId, chunk.sectionId, it.index, it.displayStart, it.displayEnd, listOf(HighlightBox(it.pageIndex, it.bounds)), precise = false)
                        }
                        _state.update {
                            it.copy(
                                status = TtsPlaybackStatus.PLAYING, isPlaying = true, currentChunk = chunk,
                                currentSentenceIndex = firstSentence?.index ?: 0, language = chunk.language,
                                voiceName = voice?.name, voiceGender = voice?.gender ?: VoiceGender.UNKNOWN,
                                chunksSpoken = it.chunksSpoken + 1,
                            )
                        }
                    }
                },
                onDone = { id -> completions.remove(id)?.complete(Unit) },
                onError = { id, code -> completions.remove(id)?.completeExceptionally(SynthesisException("Speech synthesis failed (engine error $code)")) },
                onStop = { id -> completions.remove(id)?.completeExceptionally(SynthesisException("Speech was interrupted")) },
                onRangeStart = { id, start, end, _ ->
                    val chunk = utterances[id]
                    if (chunk != null) applyPreciseRange(chunk, start, end)
                },
            ),
        )

        coroutineScope {
            rootJob = coroutineContext[Job]
            val producer = launch(Dispatchers.Default) {
                try {
                    chunkFlow.collect { channel.send(it) }
                    channel.close()
                } catch (e: CancellationException) {
                    channel.close(e)
                    throw e
                } catch (e: Throwable) {
                    channel.close(e)
                }
            }

            suspend fun speakNext(chunk: SpeechChunk, queueMode: Int): Pair<String, CompletableDeferred<Unit>> {
                val latest = preferences.preferences.first()
                val resolved = VoiceResolver.resolve(engineManager.voices(), chunk.language, latest.voiceFor(chunk.language), latest.genderFor(chunk.language))
                val voice = resolved.voice
                if (!resolved.isAvailable || voice == null) throw VoiceUnavailableException(chunk.language, resolved.availability)
                val id = "stream:$sessionId:${counter++}"
                val deferred = CompletableDeferred<Unit>()
                completions[id] = deferred
                utterances[id] = chunk
                val result = synthesizer.speakStreaming(chunk, voice.name, id, queueMode, latest.ttsSpeed)
                if (result != TextToSpeech.SUCCESS) {
                    completions.remove(id)
                    throw SynthesisException("The TTS engine rejected speech (code $result)")
                }
                if (!firstAudioRecorded) {
                    firstAudioRecorded = true
                    val latency = (System.nanoTime() - sessionStartedNanos) / 1_000_000
                    PerformanceMetrics.record("tts_time_to_first_audio_ms", latency)
                    _state.update { it.copy(firstAudioLatencyMs = latency) }
                }
                return id to deferred
            }

            val firstChunk = channel.receiveCatching()
            val firstValue = firstChunk.getOrNull()
            if (firstValue == null) {
                producer.join()
                firstChunk.exceptionOrNull()?.let { ex ->
                    if (ex !is ClosedReceiveChannelException && ex !is CancellationException) throw ex
                }
                sessionActive = false
                _state.update { it.copy(status = TtsPlaybackStatus.COMPLETED, isPlaying = false, queueExhausted = true) }
                stopStreamingService()
                return@coroutineScope
            }

            var current = firstValue
            var (currentId, done) = speakNext(firstValue, TextToSpeech.QUEUE_FLUSH)
            var queued: SpeechChunk? = null
            var queuedId: String? = null
            var queuedDone: CompletableDeferred<Unit>? = null
            var inputClosed = false

            loop@ while (true) {
                if (queued != null) {
                    done.await()
                    current = queued
                    currentId = queuedId!!
                    done = queuedDone!!
                    queued = null
                    queuedId = null
                    queuedDone = null
                    continue@loop
                }
                if (inputClosed) {
                    done.await()
                    break@loop
                }
                val event: Any? = select<Any?> {
                    done.onAwait { DONE_MARKER }
                    channel.onReceiveCatching { result ->
                        val value = result.getOrNull()
                        if (value != null) {
                            value
                        } else {
                            val ex = result.exceptionOrNull()
                            if (ex != null && ex !is ClosedReceiveChannelException && ex !is CancellationException) throw ex
                            null
                        }
                    }
                }
                when {
                    event === DONE_MARKER -> {
                        val next = channel.receiveCatching()
                        val nextChunk = next.getOrNull()
                        if (nextChunk == null) {
                            val ex = next.exceptionOrNull()
                            if (ex != null && ex !is ClosedReceiveChannelException && ex !is CancellationException) throw ex
                            inputClosed = true
                            break@loop
                        }
                        current = nextChunk
                        val pair = speakNext(nextChunk, TextToSpeech.QUEUE_FLUSH)
                        currentId = pair.first
                        done = pair.second
                    }
                    event is SpeechChunk -> {
                        queued = event
                        val pair = speakNext(event, TextToSpeech.QUEUE_ADD)
                        queuedId = pair.first
                        queuedDone = pair.second
                    }
                    else -> {
                        inputClosed = true
                        done.await()
                        break@loop
                    }
                }
            }
            producer.join()
        }
        engine.setStreamingCallbacks(null)
        sessionActive = false
        _state.update { it.copy(status = TtsPlaybackStatus.COMPLETED, isPlaying = false, queueExhausted = true, preparedAhead = 0) }
        handleCompletion(doc)
    }

    private fun applyPreciseRange(chunk: SpeechChunk, speechStart: Int, speechEnd: Int) {
        val displayRange = chunk.speechRangeToDisplay(speechStart, speechEnd) ?: return
        val sentence = chunk.sentences.firstOrNull { it.displayEnd > displayRange.first && it.displayStart <= displayRange.last }
            ?: chunk.sentences.lastOrNull { it.displayStart <= displayRange.first }
            ?: return
        val range = SpokenRange(
            documentId = chunk.documentId,
            chunkId = chunk.id,
            chunkOrdinal = chunk.ordinal,
            pageIndex = sentence.pageIndex,
            blockId = sentence.blockId,
            sectionId = chunk.sectionId,
            sentenceIndex = sentence.index,
            displayStart = displayRange.first,
            displayEnd = displayRange.last + 1,
            bounds = listOf(HighlightBox(sentence.pageIndex, sentence.bounds)),
            precise = true,
        )
        if (_spokenRange.value != range) _spokenRange.value = range
        if (_state.value.currentSentenceIndex != sentence.index) {
            _state.update { it.copy(currentSentenceIndex = sentence.index) }
        }
    }

    // ------------------------------------------------------------------ completion & continuation

    private suspend fun handleCompletion(doc: Document) {
        if (completionHandled) return
        completionHandled = true
        feederDone = false
        _state.update { it.copy(status = TtsPlaybackStatus.COMPLETED, isPlaying = false, preparedAhead = 0, queueExhausted = true) }
        sessionId?.let { audioCache.deleteSession(it) }
        val prefs = preferences.preferences.first()
        if (prefs.autoContinue) {
            val recents = runCatching { documentRepository.observeRecents(20).first() }.getOrDefault(emptyList())
            val next = recents.firstOrNull { candidate ->
                candidate.id != doc.id && candidate.accessible && candidate.pageCount.let { pc ->
                    val saved = runCatching { ttsProgressRepository.get(candidate.id) }.getOrNull()
                    pc == null || saved == null || saved.pageIndex < pc - 1
                }
            }
            if (next != null) {
                launchSession(next, resolveSavedAnchor(next.id), prefs)
                return
            }
        }
        coordinator.setActivity(UserActivity.IDLE)
        stopStreamingService()
    }

    // ------------------------------------------------------------------ navigation helpers

    private fun anchorOf(chunk: SpeechChunk): TtsAnchor {
        val first = chunk.spans.first()
        return TtsAnchor(first.pageIndex, first.blockId, first.startOffset)
    }

    private fun jump(direction: Int, granularity: NavGranularity) {
        val doc = sessionDoc ?: return
        scope.launch {
            val chunk = _state.value.currentChunk ?: return@launch
            val pc = runCatching { textProvider.pageCount(doc.id) }.getOrDefault(doc.pageCount ?: 0)
            val target = findAdjacentAnchor(doc.id, pc, chunk, direction, granularity) ?: return@launch
            launchSession(doc, target, preferences.preferences.first())
        }
    }

    private suspend fun findAdjacentAnchor(
        documentId: String,
        pageCount: Int,
        chunk: SpeechChunk,
        direction: Int,
        granularity: NavGranularity,
    ): TtsAnchor? {
        if (pageCount <= 0) return null
        val englishVariant: suspend () -> SpeechLanguage = { preferences.preferences.first().englishVariant }
        val resolver = LanguageResolver(
            sectionTextLoader = { sid -> contentRepository.getBlocksForSection(documentId, sid, 8) },
            englishVariant = englishVariant,
        )
        val pageCache = HashMap<Int, List<SpeechChunk>>()
        suspend fun chunksOf(page: Int): List<SpeechChunk> {
            if (page !in 0 until pageCount) return emptyList()
            return pageCache.getOrPut(page) {
                val blocks: List<TextBlock> = textProvider.ensurePageText(documentId, page, Priority.P1)
                if (blocks.isEmpty()) emptyList() else TextChunker.chunk(documentId, blocks.map { ChunkSourceBlock(it, resolver.resolve(it)) }, 0)
            }
        }
        suspend fun neighbor(fromPage: Int, fromIndex: Int, fromList: List<SpeechChunk>, dir: Int): SpeechChunk? {
            if (fromIndex >= 0) {
                val idx = fromIndex + dir
                if (idx in fromList.indices) return fromList[idx]
            }
            var p = fromPage + dir
            var guard = 0
            while (p in 0 until pageCount && guard++ < 40) {
                val list = chunksOf(p)
                if (list.isNotEmpty()) return if (dir > 0) list.first() else list.last()
                p += dir
            }
            return null
        }

        val firstSpan = chunk.spans.first()
        val page = firstSpan.pageIndex
        val chunks = chunksOf(page)
        val currentIndex = chunks.indexOfFirst {
            it.spans.first().blockId == firstSpan.blockId && it.spans.first().startOffset == firstSpan.startOffset
        }.let { found ->
            if (found >= 0) found else chunks.indexOfFirst { c ->
                c.spans.any { it.blockId == firstSpan.blockId && it.startOffset <= firstSpan.startOffset && firstSpan.startOffset < it.endOffset }
            }
        }
        return when (granularity) {
            NavGranularity.CHUNK -> neighbor(page, currentIndex, chunks, direction)?.let(::anchorOf)
            NavGranularity.PARAGRAPH -> {
                var curPage = page
                var curIndex = currentIndex
                var curList = chunks
                var guard = 0
                while (guard++ < 80) {
                    val n = neighbor(curPage, curIndex, curList, direction) ?: return null
                    val nPage = n.spans.first().pageIndex
                    val nList = chunksOf(nPage)
                    curPage = nPage
                    curIndex = nList.indexOfFirst { it.id == n.id }
                    curList = nList
                    if (n.paragraphKey != chunk.paragraphKey) {
                        var result = n
                        if (direction < 0) {
                            var g2 = 0
                            while (g2++ < 40) {
                                val prev = neighbor(curPage, curIndex, curList, -1) ?: break
                                if (prev.paragraphKey != n.paragraphKey) break
                                result = prev
                                val pp = prev.spans.first().pageIndex
                                val pl = chunksOf(pp)
                                curPage = pp
                                curList = pl
                                curIndex = pl.indexOfFirst { it.id == prev.id }
                            }
                        }
                        return anchorOf(result)
                    }
                }
                null
            }
            NavGranularity.SECTION -> {
                val sections = textProvider.getStructure(documentId)?.sections ?: return null
                if (sections.isEmpty()) return null
                val currentIdx = sections.indexOfFirst { it.id == chunk.sectionId }.let { found ->
                    if (found >= 0) found else sections.indexOfLast { chunk.pageIndex in it.startPage..it.endPage }
                }
                val targetIdx = if (currentIdx >= 0) {
                    currentIdx + direction
                } else if (direction > 0) {
                    sections.indexOfFirst { it.startPage > chunk.pageIndex }
                } else {
                    sections.indexOfLast { it.startPage < chunk.pageIndex }
                }
                val target = sections.getOrNull(targetIdx) ?: return null
                TtsAnchor(pageIndex = target.startPage.coerceIn(0, pageCount - 1), blockId = null, textOffset = 0)
            }
        }
    }

    // ------------------------------------------------------------------ streaming service glue

    private fun startStreamingService() {
        runCatching { StreamingTtsService.start(context) }
            .onFailure { logger.w(TAG, "Could not start streaming TTS service: ${it.message}") }
    }

    private fun stopStreamingService() {
        runCatching { context.stopService(android.content.Intent(context, StreamingTtsService::class.java)) }
    }

    companion object {
        private const val TAG = "TtsController"
        private val DONE_MARKER = Any()
    }
}
