package com.pdfreader.core.common.model

/**
 * The speech languages supported by the application. Exactly these three variants exist:
 * European Portuguese only (never pt-BR), US English and British English.
 */
enum class SpeechLanguage(val tag: String, val displayName: String, val language: String, val region: String) {
    PT_PT("pt-PT", "Português (Portugal)", "pt", "PT"),
    EN_US("en-US", "English (US)", "en", "US"),
    EN_GB("en-GB", "English (UK)", "en", "GB");

    val isEnglish: Boolean get() = language == "en"
    val isPortuguese: Boolean get() = language == "pt"

    companion object {
        fun fromTag(tag: String?): SpeechLanguage? {
            if (tag == null) return null
            val normalised = tag.replace('_', '-')
            return entries.firstOrNull { it.tag.equals(normalised, ignoreCase = true) }
        }

        /** Document-level detection output, independent of regional variant. */
        fun forDetected(detected: DetectedLanguage, englishVariant: SpeechLanguage = EN_US): SpeechLanguage =
            when (detected) {
                DetectedLanguage.PORTUGUESE -> PT_PT
                DetectedLanguage.ENGLISH -> if (englishVariant == EN_GB) EN_GB else EN_US
            }
    }
}

enum class DetectedLanguage { PORTUGUESE, ENGLISH }

enum class VoiceGender(val label: String) { MALE("Male"), FEMALE("Female"), UNKNOWN("Unspecified") }

/** A voice reported by the platform TextToSpeech engine. */
data class TtsVoiceInfo(
    val name: String,
    val localeTag: String,
    val language: String,
    val region: String,
    val gender: VoiceGender,
    val quality: Int,
    val latency: Int,
    val requiresNetwork: Boolean,
)

enum class VoiceAvailability {
    AVAILABLE,
    LANGUAGE_NOT_SUPPORTED,
    NO_LOCAL_VOICE,
    SELECTED_VOICE_MISSING,
}

data class ResolvedVoice(
    val availability: VoiceAvailability,
    val voice: TtsVoiceInfo? = null,
    val requestedLanguage: SpeechLanguage,
    val requestedGender: VoiceGender = VoiceGender.UNKNOWN,
) {
    val isAvailable: Boolean get() = availability == VoiceAvailability.AVAILABLE && voice != null
}

data class TtsSettings(
    val languageTag: String,
    val voiceName: String? = null,
    val gender: VoiceGender = VoiceGender.UNKNOWN,
    val updatedAt: Long = 0L,
)

data class TtsProgress(
    val documentId: String,
    val chunkOrdinal: Int,
    val blockId: String?,
    val pageIndex: Int,
    val textOffset: Int,
    val sentenceIndex: Int,
    val snippet: String?,
    val updatedAt: Long,
)

enum class TtsBackendType(val label: String, val description: String) {
    BUFFERED_MEDIA3(
        "Buffered (Media3)",
        "Synthesises chunks to temporary audio files played in sequence by Media3 ExoPlayer with MediaSession and gapless background playback.",
    ),
    STREAMING_TTS(
        "Streaming (direct TTS)",
        "Speaks chunks directly through the Android TextToSpeech engine. Lower latency, but pause resumes the current chunk from its start.",
    ),
}

/** A deterministic playback starting point. */
data class TtsAnchor(
    val pageIndex: Int,
    val blockId: String? = null,
    val textOffset: Int = 0,
    val chunkOrdinal: Int? = null,
)

enum class ChunkKind { TITLE, HEADING, PARAGRAPH, LIST_ITEM, TABLE, FOOTNOTE, UNKNOWN }

/** Maps a contiguous range of a chunk back to its original text block. */
data class SourceSpan(
    val blockId: String,
    val pageIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val bounds: PageRect,
    val sentenceIndex: Int,
    val blockType: BlockType,
    val paragraphKey: String,
)

/** Ranges of one sentence in both display text and speech text, with source coordinates. */
data class SentenceSpan(
    val index: Int,
    val displayStart: Int,
    val displayEnd: Int,
    val speechStart: Int,
    val speechEnd: Int,
    val blockId: String,
    val bounds: PageRect,
    val pageIndex: Int,
    val blockStartOffset: Int,
    val blockEndOffset: Int,
)

/**
 * A unit of speech produced incrementally from page text.
 *
 * [displayText] is the readable text (paragraphs separated by a newline, whitespace collapsed).
 * [speechText] is what is sent to the TTS engine. It differs from displayText only by
 * whitespace normalisation and control-character removal; [speechToDisplay] maps every
 * character index of speechText to the index of the displayText character it came from,
 * so speech range callbacks can be translated back to source text and PDF coordinates.
 */
data class SpeechChunk(
    val id: String,
    val documentId: String,
    val ordinal: Int,
    val pageIndex: Int,
    val sectionId: String?,
    val displayText: String,
    val speechText: String,
    val language: SpeechLanguage,
    val kind: ChunkKind,
    val paragraphKey: String,
    val spans: List<SourceSpan>,
    val sentences: List<SentenceSpan>,
    val speechToDisplay: List<Int>,
) {
    val endPageIndex: Int get() = spans.maxOfOrNull { it.pageIndex } ?: pageIndex

    /** Maps a speech range [start, end) to a display range, clamped to valid bounds. */
    fun speechRangeToDisplay(start: Int, end: Int): IntRange? {
        if (speechToDisplay.isEmpty()) return null
        val s = start.coerceIn(0, speechToDisplay.size - 1)
        val e = (end - 1).coerceIn(s, speechToDisplay.size - 1)
        val dStart = speechToDisplay[s]
        val dEnd = speechToDisplay[e] + 1
        return dStart until dEnd
    }

    fun sentenceAtSpeechOffset(offset: Int): SentenceSpan? {
        val displayOffset = speechToDisplay.getOrNull(offset.coerceIn(0, speechToDisplay.lastIndex.coerceAtLeast(0))) ?: return null
        return sentences.firstOrNull { displayOffset >= it.displayStart && displayOffset < it.displayEnd }
            ?: sentences.lastOrNull { displayOffset >= it.displayStart }
    }
}

/** A range currently being spoken, expressed in the original document. */
data class SpokenRange(
    val documentId: String,
    val chunkId: String,
    val chunkOrdinal: Int,
    val pageIndex: Int,
    val blockId: String,
    val sectionId: String?,
    val sentenceIndex: Int,
    val displayStart: Int,
    val displayEnd: Int,
    val bounds: List<HighlightBox>,
    val precise: Boolean,
)

data class HighlightBox(val pageIndex: Int, val bounds: PageRect)

/** A chunk whose audio has been prepared (buffered backend) and its measured duration. */
data class PreparedChunk(
    val chunk: SpeechChunk,
    val audioPath: String?,
    val durationMs: Long,
    val synthesizedAtNanos: Long = 0L,
)
