package com.pdfreader.feature.tts

import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.pdfreader.core.common.model.SpeechChunk
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TtsAnchor
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.common.model.VoiceAvailability
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.port.ErrorKind
import com.pdfreader.feature.tts.engine.AndroidTtsEngine

enum class TtsPlaybackStatus { IDLE, PREPARING, PLAYING, PAUSED, COMPLETED, ERROR }

data class TtsError(
    val kind: ErrorKind,
    val message: String,
    val language: SpeechLanguage? = null,
    val availability: VoiceAvailability? = null,
)

data class TtsUiState(
    val status: TtsPlaybackStatus = TtsPlaybackStatus.IDLE,
    val documentId: String? = null,
    val documentTitle: String? = null,
    val backend: TtsBackendType = TtsBackendType.BUFFERED_MEDIA3,
    val currentChunk: SpeechChunk? = null,
    val currentSentenceIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val speed: Float = 1.0f,
    val preparedAhead: Int = 0,
    val language: SpeechLanguage? = null,
    val voiceName: String? = null,
    val voiceGender: VoiceGender = VoiceGender.UNKNOWN,
    val error: TtsError? = null,
    val sleepTimerEndsAt: Long? = null,
    val autoContinue: Boolean = true,
    val lookahead: Int = 3,
    val firstAudioLatencyMs: Long? = null,
    val chunksSpoken: Long = 0L,
    val queueExhausted: Boolean = false,
) {
    val isActive: Boolean get() = status == TtsPlaybackStatus.PLAYING || status == TtsPlaybackStatus.PREPARING || status == TtsPlaybackStatus.PAUSED
}

class VoiceUnavailableException(val language: SpeechLanguage, val availability: VoiceAvailability) :
    Exception(voiceUnavailableMessage(language, availability))

fun voiceUnavailableMessage(language: SpeechLanguage, availability: VoiceAvailability): String = when (availability) {
    VoiceAvailability.LANGUAGE_NOT_SUPPORTED ->
        "No ${language.displayName} (${language.tag}) voice is installed on this device. Voices from other languages or regions are never substituted."
    VoiceAvailability.NO_LOCAL_VOICE ->
        "The ${language.displayName} (${language.tag}) voice is not available for offline use on this device."
    VoiceAvailability.SELECTED_VOICE_MISSING ->
        "The selected ${language.displayName} voice is no longer available. Choose another voice in Settings."
    VoiceAvailability.AVAILABLE -> ""
}

enum class NavGranularity { CHUNK, PARAGRAPH, SECTION }

/** Synthesises one chunk into a WAV file using a resolved engine voice. */
@javax.inject.Singleton
class FileTtsSynthesizer @javax.inject.Inject constructor(private val engine: AndroidTtsEngine) {
    suspend fun synthesize(chunk: SpeechChunk, voiceName: String, sessionId: String, outputFile: java.io.File): Long {
        val utteranceId = "synth:$sessionId:${chunk.ordinal}"
        return engine.synthesizeToFile(chunk.speechText, voiceName, utteranceId, outputFile)
    }

    suspend fun speakStreaming(chunk: SpeechChunk, voiceName: String, utteranceId: String, queueMode: Int, rate: Float): Int =
        engine.speakStreaming(chunk.speechText, voiceName, utteranceId, queueMode, rate)

    fun queueFlush(): Int = TextToSpeech.QUEUE_FLUSH
    fun queueAdd(): Int = TextToSpeech.QUEUE_ADD
}
