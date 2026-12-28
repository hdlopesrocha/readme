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
import com.pdfreader.core.common.model.PageOrientation
import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.PhysicalTrackingMode
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.RecenterBehavior
import com.pdfreader.core.common.model.SpatialArrangement
import com.pdfreader.core.common.model.SpatialBackground
import com.pdfreader.core.common.model.SpatialLayoutMode
import com.pdfreader.core.common.model.SpatialMenuPosition
import com.pdfreader.core.common.model.SpatialNavigationMode
import com.pdfreader.core.common.model.SpatialPreferences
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
        // Spatial reading preferences
        val spatialReadingMode = stringPreferencesKey("spatial_reading_mode")
        val spatialNavigationMode = stringPreferencesKey("spatial_navigation_mode")
        val spatialTrackingMode = stringPreferencesKey("spatial_tracking_mode")
        val spatialDefaultDistance = floatPreferencesKey("spatial_default_distance_m")
        val spatialDefaultHeight = floatPreferencesKey("spatial_default_height_m")
        val spatialPageScale = floatPreferencesKey("spatial_page_scale")
        val spatialPageOrientation = stringPreferencesKey("spatial_page_orientation")
        val spatialPagePosture = stringPreferencesKey("spatial_page_posture")
        val spatialLayoutMode = stringPreferencesKey("spatial_layout_mode")
        val spatialArrangement = stringPreferencesKey("spatial_arrangement")
        val spatialDegreesPerPage = floatPreferencesKey("spatial_degrees_per_page")
        val spatialRotationSensitivity = floatPreferencesKey("spatial_rotation_sensitivity")
        val spatialNavigationSpeed = floatPreferencesKey("spatial_navigation_speed")
        val spatialTransitionDuration = intPreferencesKey("spatial_transition_duration_ms")
        val spatialHaptics = booleanPreferencesKey("spatial_haptic_feedback")
        val spatialMenuVisible = booleanPreferencesKey("spatial_menu_visible")
        val spatialMenuPosition = stringPreferencesKey("spatial_menu_position")
        val spatialContextualControls = booleanPreferencesKey("spatial_contextual_controls")
        val spatialRecenterBehavior = stringPreferencesKey("spatial_recenter_behavior")
        val spatialBackground = stringPreferencesKey("spatial_background")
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
            spatial = SpatialPreferences(
                readingMode = prefs[Keys.spatialReadingMode].toEnum(defaults.spatial.readingMode),
                navigationMode = prefs[Keys.spatialNavigationMode].toEnum(defaults.spatial.navigationMode),
                trackingMode = prefs[Keys.spatialTrackingMode].toEnum(defaults.spatial.trackingMode),
                defaultDistanceMeters = prefs[Keys.spatialDefaultDistance] ?: defaults.spatial.defaultDistanceMeters,
                defaultHeightMeters = prefs[Keys.spatialDefaultHeight] ?: defaults.spatial.defaultHeightMeters,
                pageScale = prefs[Keys.spatialPageScale] ?: defaults.spatial.pageScale,
                pageOrientation = prefs[Keys.spatialPageOrientation].toEnum(defaults.spatial.pageOrientation),
                pagePosture = prefs[Keys.spatialPagePosture].toEnum(defaults.spatial.pagePosture),
                layoutMode = prefs[Keys.spatialLayoutMode].toEnum(defaults.spatial.layoutMode),
                arrangement = prefs[Keys.spatialArrangement].toEnum(defaults.spatial.arrangement),
                degreesPerPage = prefs[Keys.spatialDegreesPerPage] ?: defaults.spatial.degreesPerPage,
                rotationSensitivity = prefs[Keys.spatialRotationSensitivity] ?: defaults.spatial.rotationSensitivity,
                navigationSpeed = prefs[Keys.spatialNavigationSpeed] ?: defaults.spatial.navigationSpeed,
                transitionDurationMs = prefs[Keys.spatialTransitionDuration] ?: defaults.spatial.transitionDurationMs,
                hapticFeedback = prefs[Keys.spatialHaptics] ?: defaults.spatial.hapticFeedback,
                menuVisible = prefs[Keys.spatialMenuVisible] ?: defaults.spatial.menuVisible,
                menuPosition = prefs[Keys.spatialMenuPosition].toEnum(defaults.spatial.menuPosition),
                contextualControls = prefs[Keys.spatialContextualControls] ?: defaults.spatial.contextualControls,
                recenterBehavior = prefs[Keys.spatialRecenterBehavior].toEnum(defaults.spatial.recenterBehavior),
                background = prefs[Keys.spatialBackground].toEnum(defaults.spatial.background),
            ).sanitized(),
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

    override suspend fun setSpatialPreferences(value: com.pdfreader.core.common.model.SpatialPreferences) = edit { prefs ->
        val v = value.sanitized()
        prefs[Keys.spatialReadingMode] = enumName(v.readingMode)
        prefs[Keys.spatialNavigationMode] = enumName(v.navigationMode)
        prefs[Keys.spatialTrackingMode] = enumName(v.trackingMode)
        prefs[Keys.spatialDefaultDistance] = v.defaultDistanceMeters
        prefs[Keys.spatialDefaultHeight] = v.defaultHeightMeters
        prefs[Keys.spatialPageScale] = v.pageScale
        prefs[Keys.spatialPageOrientation] = enumName(v.pageOrientation)
        prefs[Keys.spatialPagePosture] = enumName(v.pagePosture)
        prefs[Keys.spatialLayoutMode] = enumName(v.layoutMode)
        prefs[Keys.spatialArrangement] = enumName(v.arrangement)
        prefs[Keys.spatialDegreesPerPage] = v.degreesPerPage
        prefs[Keys.spatialRotationSensitivity] = v.rotationSensitivity
        prefs[Keys.spatialNavigationSpeed] = v.navigationSpeed
        prefs[Keys.spatialTransitionDuration] = v.transitionDurationMs
        prefs[Keys.spatialHaptics] = v.hapticFeedback
        prefs[Keys.spatialMenuVisible] = v.menuVisible
        prefs[Keys.spatialMenuPosition] = enumName(v.menuPosition)
        prefs[Keys.spatialContextualControls] = v.contextualControls
        prefs[Keys.spatialRecenterBehavior] = enumName(v.recenterBehavior)
        prefs[Keys.spatialBackground] = enumName(v.background)
    }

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
