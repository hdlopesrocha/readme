package com.pdfreader.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pdfreader.core.common.model.LibrarySort
import com.pdfreader.core.common.model.ReaderTheme
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.ThemeMode
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.common.model.UserPreferences
import com.pdfreader.core.common.model.ViewerMode
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.repository.PreferencesRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(name = "pdf_reader_preferences")

@Singleton
class DataStorePreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : PreferencesRepository {

    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val readerTheme = stringPreferencesKey("reader_theme")
        val viewerMode = stringPreferencesKey("viewer_mode")
        val defaultSort = stringPreferencesKey("default_sort")
        val ttsSpeed = floatPreferencesKey("tts_speed")
        val englishVariant = stringPreferencesKey("english_variant")
        val ttsBackend = stringPreferencesKey("tts_backend")
        val autoContinue = booleanPreferencesKey("auto_continue")
        val followPlayback = booleanPreferencesKey("follow_playback")
        val voicePt = stringPreferencesKey("voice_pt")
        val voiceEnUs = stringPreferencesKey("voice_en_us")
        val voiceEnGb = stringPreferencesKey("voice_en_gb")
        val genderPt = stringPreferencesKey("gender_pt")
        val genderEn = stringPreferencesKey("gender_en")
        val chunkLookahead = intPreferencesKey("chunk_lookahead")
        val preferPdfium = booleanPreferencesKey("prefer_pdfium")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val showReadingProgress = booleanPreferencesKey("show_reading_progress")
    }

    override val preferences: Flow<UserPreferences> = context.userPreferencesDataStore.data.map { prefs ->
        val defaults = UserPreferences()
        UserPreferences(
            themeMode = prefs[Keys.themeMode].toEnum(defaults.themeMode),
            readerTheme = prefs[Keys.readerTheme].toEnum(defaults.readerTheme),
            defaultViewerMode = prefs[Keys.viewerMode].toEnum(defaults.defaultViewerMode),
            defaultSort = prefs[Keys.defaultSort].toEnum(defaults.defaultSort),
            ttsSpeed = (prefs[Keys.ttsSpeed] ?: defaults.ttsSpeed).coerceIn(0.5f, 2.5f),
            englishVariant = (prefs[Keys.englishVariant].toEnum(defaults.englishVariant)).let {
                if (it == SpeechLanguage.EN_GB) SpeechLanguage.EN_GB else SpeechLanguage.EN_US
            },
            ttsBackend = prefs[Keys.ttsBackend].toEnum(defaults.ttsBackend),
            autoContinue = prefs[Keys.autoContinue] ?: defaults.autoContinue,
            followPlayback = prefs[Keys.followPlayback] ?: defaults.followPlayback,
            preferredVoicePt = prefs[Keys.voicePt],
            preferredVoiceEnUs = prefs[Keys.voiceEnUs],
            preferredVoiceEnGb = prefs[Keys.voiceEnGb],
            preferredGenderPt = prefs[Keys.genderPt].toEnum(defaults.preferredGenderPt),
            preferredGenderEn = prefs[Keys.genderEn].toEnum(defaults.preferredGenderEn),
            chunkLookahead = (prefs[Keys.chunkLookahead] ?: defaults.chunkLookahead).coerceIn(1, 8),
            preferPdfium = prefs[Keys.preferPdfium] ?: defaults.preferPdfium,
            keepScreenOn = prefs[Keys.keepScreenOn] ?: defaults.keepScreenOn,
            showReadingProgress = prefs[Keys.showReadingProgress] ?: defaults.showReadingProgress,
        )
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T {
        if (this == null) return default
        return enumValues<T>().firstOrNull { it.name == this } ?: default
    }

    private fun enumName(value: Enum<*>): String = value.name

    override suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.themeMode] = enumName(mode) }
    override suspend fun setReaderTheme(theme: ReaderTheme) = edit { it[Keys.readerTheme] = enumName(theme) }
    override suspend fun setDefaultViewerMode(mode: ViewerMode) = edit { it[Keys.viewerMode] = enumName(mode) }
    override suspend fun setDefaultSort(sort: LibrarySort) = edit { it[Keys.defaultSort] = enumName(sort) }
    override suspend fun setTtsSpeed(speed: Float) = edit { it[Keys.ttsSpeed] = speed.coerceIn(0.5f, 2.5f) }
    override suspend fun setEnglishVariant(variant: SpeechLanguage) = edit {
        it[Keys.englishVariant] = if (variant == SpeechLanguage.EN_GB) SpeechLanguage.EN_GB.name else SpeechLanguage.EN_US.name
    }
    override suspend fun setTtsBackend(backend: TtsBackendType) = edit { it[Keys.ttsBackend] = enumName(backend) }
    override suspend fun setAutoContinue(enabled: Boolean) = edit { it[Keys.autoContinue] = enabled }
    override suspend fun setFollowPlayback(enabled: Boolean) = edit { it[Keys.followPlayback] = enabled }
    override suspend fun setPreferredVoice(language: SpeechLanguage, voiceName: String?) = edit { prefs ->
        val key = when (language) {
            SpeechLanguage.PT_PT -> Keys.voicePt
            SpeechLanguage.EN_US -> Keys.voiceEnUs
            SpeechLanguage.EN_GB -> Keys.voiceEnGb
        }
        if (voiceName == null) prefs.remove(key) else prefs[key] = voiceName
    }
    override suspend fun setPreferredGender(language: SpeechLanguage, gender: VoiceGender) = edit { prefs ->
        val key = if (language.isPortuguese) Keys.genderPt else Keys.genderEn
        prefs[key] = enumName(gender)
    }
    override suspend fun setChunkLookahead(count: Int) = edit { it[Keys.chunkLookahead] = count.coerceIn(1, 8) }
    override suspend fun setPreferPdfium(prefer: Boolean) = edit { it[Keys.preferPdfium] = prefer }
    override suspend fun setKeepScreenOn(enabled: Boolean) = edit { it[Keys.keepScreenOn] = enabled }

    private suspend fun edit(transform: (MutablePreferences) -> Unit) {
        context.userPreferencesDataStore.edit { prefs -> transform(prefs) }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataStoreModule {
    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(impl: DataStorePreferencesRepository): PreferencesRepository
}
