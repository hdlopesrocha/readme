package com.pdfreader.feature.tts.engine

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TtsVoiceInfo
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.port.TtsVoiceCatalog
import com.pdfreader.core.common.voice.VoiceGenderClassifier
import com.pdfreader.feature.tts.voice.WavUtil
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TtsEngineException(message: String, cause: Throwable? = null) : Exception(message, cause)
class SynthesisException(message: String, cause: Throwable? = null) : Exception(message, cause)
class VoiceSelectionException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class StreamingCallbacks(
    val onStart: (String) -> Unit,
    val onDone: (String) -> Unit,
    val onError: (String, Int) -> Unit,
    val onRangeStart: (String, Int, Int, Int) -> Unit,
    val onStop: (String) -> Unit,
)

/**
 * Single wrapper around android.speech.tts.TextToSpeech. It initialises lazily, exposes the
 * engine's voices, applies a specific voice via setLanguage + setVoice (verifying both),
 * synthesises to WAV files with synthesizeToFile and speaks sequentially for the streaming
 * backend. All calls into TextToSpeech are marshalled onto the main looper.
 */
@Singleton
class AndroidTtsEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private class SynthRequest(val continuation: kotlinx.coroutines.CancellableContinuation<Unit>)

    private val initLock = Mutex()
    private val synthLock = Mutex()

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var initialized = false
    private val pendingSynth = ConcurrentHashMap<String, SynthRequest>()
    private val androidVoices = ConcurrentHashMap<String, Voice>()

    @Volatile
    private var streamingCallbacks: StreamingCallbacks? = null

    @Volatile
    private var lastAppliedVoice: String? = null

    @Volatile
    private var lastSpeechRate: Float = 1.0f

    private val utteranceListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            if (utteranceId != null) streamingCallbacks?.onStart?.invoke(utteranceId)
        }

        override fun onDone(utteranceId: String?) {
            if (utteranceId == null) return
            val pending = pendingSynth.remove(utteranceId)
            if (pending != null) {
                if (pending.continuation.isActive) pending.continuation.resume(Unit)
            } else {
                streamingCallbacks?.onDone?.invoke(utteranceId)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            onError(utteranceId, TextToSpeech.ERROR)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            if (utteranceId == null) return
            val pending = pendingSynth.remove(utteranceId)
            if (pending != null) {
                if (pending.continuation.isActive) {
                    pending.continuation.resumeWithException(SynthesisException("Speech synthesis failed (engine error $errorCode)"))
                }
            } else {
                streamingCallbacks?.onError?.invoke(utteranceId, errorCode)
            }
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            if (utteranceId == null) return
            val pending = pendingSynth.remove(utteranceId)
            if (pending != null) {
                if (pending.continuation.isActive) {
                    pending.continuation.resumeWithException(SynthesisException("Speech synthesis was interrupted"))
                }
            } else {
                streamingCallbacks?.onStop?.invoke(utteranceId)
            }
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            if (utteranceId != null) streamingCallbacks?.onRangeStart?.invoke(utteranceId, start, end, frame)
        }
    }

    suspend fun ensureInitialized(): Boolean {
        if (initialized) return true
        return initLock.withLock {
            if (initialized) return@withLock true
            withContext(Dispatchers.Main.immediate) {
                // The first bind can fail transiently right after boot or after the engine was
                // updated; retry once before reporting that no engine is available.
                var attempt = 0
                while (attempt < 2) {
                    attempt++
                    val ready = CompletableDeferred<Int>()
                    val engine = try {
                        TextToSpeech(context.applicationContext) { status -> ready.complete(status) }
                    } catch (e: Throwable) {
                        null
                    }
                    if (engine == null) continue
                    val status = withTimeoutOrNull(INIT_TIMEOUT_MS) { ready.await() } ?: TextToSpeech.ERROR
                    if (status == TextToSpeech.SUCCESS) {
                        engine.setOnUtteranceProgressListener(utteranceListener)
                        tts = engine
                        refreshVoiceMap(engine)
                        initialized = true
                        return@withContext true
                    }
                    runCatching { engine.shutdown() }
                }
                false
            }
        }
    }

    private fun refreshVoiceMap(engine: TextToSpeech) {
        val voices = try {
            engine.voices
        } catch (e: Throwable) {
            null
        }
        if (voices != null) {
            androidVoices.clear()
            for (v in voices) {
                val name = v.name ?: continue
                androidVoices[name] = v
            }
        }
    }

    /** Discovers the engine's voices. Returns an empty list if no engine is usable. */
    suspend fun availableVoices(): List<TtsVoiceInfo> {
        if (!ensureInitialized()) return emptyList()
        val engine = tts ?: return emptyList()
        return withContext(Dispatchers.Main.immediate) {
            refreshVoiceMap(engine)
            androidVoices.values.mapNotNull { v ->
                val name = v.name ?: return@mapNotNull null
                val locale = v.locale ?: return@mapNotNull null
                val tag = "${locale.language}-${locale.country}"
                TtsVoiceInfo(
                    name = name,
                    localeTag = tag,
                    language = locale.language,
                    region = locale.country,
                    gender = VoiceGenderClassifier.classify(name, tag),
                    quality = v.quality,
                    latency = v.latency,
                    requiresNetwork = v.isNetworkConnectionRequired,
                )
            }.sortedWith(compareBy<TtsVoiceInfo> { it.localeTag }.thenBy { it.name })
        }
    }

    suspend fun defaultEnginePackage(): String? = withContext(Dispatchers.Main.immediate) {
        runCatching { tts?.defaultEngine }.getOrNull()
    }

    private suspend fun applyVoice(engine: TextToSpeech, voiceName: String): Boolean = withContext(Dispatchers.Main.immediate) {
        var voice = androidVoices[voiceName]
        if (voice == null) {
            refreshVoiceMap(engine)
            voice = androidVoices[voiceName]
        }
        if (voice == null) return@withContext false
        if (lastAppliedVoice == voiceName) return@withContext true
        val locale = voice.locale ?: return@withContext false
        val langResult = engine.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            return@withContext false
        }
        val voiceResult = try {
            engine.setVoice(voice)
        } catch (e: Throwable) {
            TextToSpeech.ERROR
        }
        if (voiceResult != TextToSpeech.SUCCESS) return@withContext false
        lastAppliedVoice = voiceName
        true
    }

    /**
     * Synthesises [text] into [outputFile] (WAV) using the named engine voice. Returns the
     * audio duration in milliseconds. Throws [VoiceSelectionException] or
     * [SynthesisException] on failure.
     */
    suspend fun synthesizeToFile(text: String, voiceName: String, utteranceId: String, outputFile: File): Long {
        if (!ensureInitialized()) throw TtsEngineException("No text-to-speech engine is available on this device")
        val engine = tts ?: throw TtsEngineException("Text-to-speech engine is not initialised")
        if (text.isBlank()) throw SynthesisException("Nothing to synthesise")
        synthLock.withLock {
            if (!applyVoice(engine, voiceName)) {
                throw VoiceSelectionException("The selected voice is not available: $voiceName")
            }
            outputFile.parentFile?.mkdirs()
            runCatching { if (outputFile.exists()) outputFile.delete() }
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine<Unit> { cont ->
                    pendingSynth[utteranceId] = SynthRequest(cont)
                    val params = Bundle().apply {
                        putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                    }
                    val result = try {
                        engine.synthesizeToFile(text, params, outputFile, utteranceId)
                    } catch (e: Throwable) {
                        pendingSynth.remove(utteranceId)
                        if (cont.isActive) cont.resumeWithException(SynthesisException("synthesizeToFile failed: ${e.message}", e))
                        return@suspendCancellableCoroutine
                    }
                    if (result != TextToSpeech.SUCCESS) {
                        pendingSynth.remove(utteranceId)
                        if (cont.isActive) {
                            cont.resumeWithException(SynthesisException("The TTS engine rejected file synthesis (code $result)"))
                        }
                    }
                    cont.invokeOnCancellation {
                        pendingSynth.remove(utteranceId)
                        runCatching { engine.stop() }
                        runCatching { outputFile.delete() }
                    }
                }
            }
            val info = readWavInfo(outputFile)
            if (info == null) {
                runCatching { outputFile.delete() }
                throw SynthesisException("The TTS engine did not produce a valid WAV file")
            }
            return info.durationMs
        }
    }

    private fun readWavInfo(file: File): WavUtil.WavInfo? {
        return try {
            if (!file.exists() || file.length() <= 44) return null
            val headerLength = minOf(file.length(), 1024L).toInt()
            val header = ByteArray(headerLength)
            FileInputStream(file).use { input ->
                var read = 0
                while (read < headerLength) {
                    val n = input.read(header, read, headerLength - read)
                    if (n <= 0) break
                    read += n
                }
            }
            WavUtil.parse(header, file.length())
        } catch (e: Throwable) {
            null
        }
    }

    // ------------------------------------------------------------------ streaming (approach A)

    fun setStreamingCallbacks(callbacks: StreamingCallbacks?) {
        streamingCallbacks = callbacks
    }

    suspend fun speakStreaming(
        text: String,
        voiceName: String,
        utteranceId: String,
        queueMode: Int,
        speechRate: Float,
    ): Int {
        if (!ensureInitialized()) throw TtsEngineException("No text-to-speech engine is available on this device")
        val engine = tts ?: throw TtsEngineException("Text-to-speech engine is not initialised")
        return withContext(Dispatchers.Main.immediate) {
            if (!applyVoice(engine, voiceName)) {
                throw VoiceSelectionException("The selected voice is not available: $voiceName")
            }
            if (lastSpeechRate != speechRate) {
                engine.setSpeechRate(speechRate)
                lastSpeechRate = speechRate
            }
            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            }
            engine.speak(text, queueMode, params, utteranceId)
        }
    }

    suspend fun stopSpeaking() {
        withContext(Dispatchers.Main.immediate) {
            runCatching { tts?.stop() }
        }
    }

    suspend fun setSpeechRate(rate: Float) {
        if (!ensureInitialized()) return
        withContext(Dispatchers.Main.immediate) {
            if (lastSpeechRate != rate) {
                lastSpeechRate = rate
                runCatching { tts?.setSpeechRate(rate) }
            }
        }
    }

    fun shutdown() {
        streamingCallbacks = null
        pendingSynth.clear()
        runCatching { tts?.shutdown() }
        tts = null
        initialized = false
        lastAppliedVoice = null
    }

    companion object {
        private const val INIT_TIMEOUT_MS = 6_000L
    }
}

/** Voice discovery facade with cached results. */
@Singleton
class TtsEngineManager @Inject constructor(
    val engine: AndroidTtsEngine,
) : TtsVoiceCatalog {
    private val _voices = MutableStateFlow<List<TtsVoiceInfo>>(emptyList())
    val voices: StateFlow<List<TtsVoiceInfo>> = _voices.asStateFlow()

    @Volatile
    private var engineAvailable: Boolean? = null

    override suspend fun isEngineAvailable(): Boolean = isAvailable()

    suspend fun isAvailable(): Boolean {
        val ok = engine.ensureInitialized()
        engineAvailable = ok
        return ok
    }

    override suspend fun refresh(): List<TtsVoiceInfo> = refreshVoices()

    suspend fun refreshVoices(): List<TtsVoiceInfo> {
        val list = engine.availableVoices()
        _voices.value = list
        engineAvailable = list.isNotEmpty() || engine.ensureInitialized()
        return list
    }

    override suspend fun voices(): List<TtsVoiceInfo> {
        if (_voices.value.isEmpty()) return refreshVoices()
        return _voices.value
    }

    fun genderFor(voice: TtsVoiceInfo): VoiceGender = voice.gender

    override suspend fun enginePackage(): String? = engine.defaultEnginePackage()

    fun languageTagFor(language: SpeechLanguage): String = language.tag
}
