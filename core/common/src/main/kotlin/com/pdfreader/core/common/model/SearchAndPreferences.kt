package com.pdfreader.core.common.model

data class SearchEntry(
    val documentId: String,
    val pageIndex: Int,
    val sectionId: String?,
    val blockId: String,
    val originalText: String,
    val searchableText: String,
    val orderIndex: Int,
    val id: Long = 0L,
)

data class SearchRequest(
    val query: String,
    val documentId: String? = null,
    val phrase: Boolean = false,
    val limit: Int = 50,
)

data class SearchHit(
    val documentId: String,
    val pageIndex: Int,
    val sectionId: String?,
    val blockId: String,
    val originalText: String,
    /** Snippet with `<b>`/`</b>` markers around matching terms. */
    val snippet: String,
    /** Higher is better. */
    val score: Float,
)

data class SearchHistoryEntry(
    val query: String,
    val lastUsedAt: Long,
    val useCount: Int,
)

data class SnippetSegment(val text: String, val highlighted: Boolean)

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

/** How PDF pages are presented. [AUTO] follows the app theme (night pages in dark theme). */
enum class ReaderTheme(val label: String) {
    AUTO("Automatic"),
    NORMAL("Original"),
    SEPIA("Sepia"),
    NIGHT("Night"),
}

enum class ViewerMode(val label: String) {
    SINGLE_PAGE("Single page"),
    CONTINUOUS("Continuous scroll"),
    TWO_PAGE("Two-page book"),
}

enum class FitMode(val label: String) { FIT_WIDTH("Fit width"), FIT_PAGE("Fit page"), FREE("Free") }

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val readerTheme: ReaderTheme = ReaderTheme.AUTO,
    val defaultViewerMode: ViewerMode = ViewerMode.CONTINUOUS,
    val defaultSort: LibrarySort = LibrarySort.MODIFIED_DESC,
    val ttsSpeed: Float = 1.0f,
    val englishVariant: SpeechLanguage = SpeechLanguage.EN_US,
    val ttsBackend: TtsBackendType = TtsBackendType.BUFFERED_MEDIA3,
    val autoContinue: Boolean = true,
    val followPlayback: Boolean = true,
    val preferredVoicePt: String? = null,
    val preferredVoiceEnUs: String? = null,
    val preferredVoiceEnGb: String? = null,
    val preferredGenderPt: VoiceGender = VoiceGender.UNKNOWN,
    val preferredGenderEn: VoiceGender = VoiceGender.UNKNOWN,
    val chunkLookahead: Int = 3,
    val preferPdfium: Boolean = true,
    val keepScreenOn: Boolean = true,
    val showReadingProgress: Boolean = true,
    val spatial: SpatialPreferences = SpatialPreferences(),
) {
    /** Historically selected voice name for a speech language, if any. */
    fun voiceFor(language: SpeechLanguage): String? = when (language) {
        SpeechLanguage.PT_PT -> preferredVoicePt
        SpeechLanguage.EN_US -> preferredVoiceEnUs
        SpeechLanguage.EN_GB -> preferredVoiceEnGb
    }

    fun genderFor(language: SpeechLanguage): VoiceGender =
        if (language.isPortuguese) preferredGenderPt else preferredGenderEn
}
