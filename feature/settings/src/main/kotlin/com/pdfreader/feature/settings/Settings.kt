package com.pdfreader.feature.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.metrics.PerformanceMetrics
import com.pdfreader.core.common.model.LibrarySort
import com.pdfreader.core.common.model.PageOrientation
import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.PhysicalTrackingMode
import com.pdfreader.core.common.model.ReaderTheme
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.RecenterBehavior
import com.pdfreader.core.common.model.SpatialArrangement
import com.pdfreader.core.common.model.SpatialBackground
import com.pdfreader.core.common.model.SpatialLayoutMode
import com.pdfreader.core.common.model.SpatialMenuPosition
import com.pdfreader.core.common.model.SpatialNavigationMode
import com.pdfreader.core.common.model.SpatialPreferences
import com.pdfreader.core.common.model.ResolvedVoice
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.ThemeMode
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.common.model.TtsVoiceInfo
import com.pdfreader.core.common.model.UserPreferences
import com.pdfreader.core.common.model.ViewerMode
import com.pdfreader.core.common.model.VoiceAvailability
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.port.BackgroundWorkScheduler
import com.pdfreader.core.common.port.TtsVoiceCatalog
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.voice.VoiceResolver
import com.pdfreader.core.designsystem.Formats
import com.pdfreader.core.filesystem.CacheManager
import com.pdfreader.core.pdfengine.tiles.PdfTileCache
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject

data class SettingsUiState(
    val prefs: UserPreferences = UserPreferences(),
    val voices: List<TtsVoiceInfo> = emptyList(),
    val engineAvailable: Boolean? = null,
    val enginePackage: String? = null,
    val loadingVoices: Boolean = false,
    val cacheUsage: CacheManager.Usage? = null,
    val tileStats: PdfTileCache.CacheStats? = null,
    val diagnostics: Map<String, String> = emptyMap(),
    val message: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: PreferencesRepository,
    private val voiceCatalog: TtsVoiceCatalog,
    private val cacheManager: CacheManager,
    private val tileCache: PdfTileCache,
    private val scheduler: BackgroundWorkScheduler,
) : ViewModel() {

    private data class VoicesState(
        val voices: List<TtsVoiceInfo> = emptyList(),
        val available: Boolean? = null,
        val enginePackage: String? = null,
        val loading: Boolean = false,
    )

    private data class Extras(
        val cache: CacheManager.Usage? = null,
        val tiles: PdfTileCache.CacheStats? = null,
        val diagnostics: Map<String, String> = emptyMap(),
        val message: String? = null,
    )

    private val voicesState = MutableStateFlow(VoicesState())
    private val extras = MutableStateFlow(Extras())

    val state: StateFlow<SettingsUiState> = combine(preferences.preferences, voicesState, extras) { prefs, v, e ->
        SettingsUiState(
            prefs = prefs,
            voices = v.voices,
            engineAvailable = v.available,
            enginePackage = v.enginePackage,
            loadingVoices = v.loading,
            cacheUsage = e.cache,
            tileStats = e.tiles,
            diagnostics = e.diagnostics,
            message = e.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refreshVoices()
        refreshStats()
    }

    fun refreshVoices() {
        viewModelScope.launch {
            voicesState.update { it.copy(loading = true) }
            val ok = runCatching { voiceCatalog.isEngineAvailable() }.getOrDefault(false)
            val list = if (ok) runCatching { voiceCatalog.refresh() }.getOrDefault(emptyList()) else emptyList()
            val pkg = runCatching { voiceCatalog.enginePackage() }.getOrNull()
            voicesState.value = VoicesState(list, ok, pkg, false)
        }
    }

    fun refreshStats() {
        viewModelScope.launch {
            val usage = runCatching { withContext(Dispatchers.IO) { cacheManager.usage() } }.getOrNull()
            val tiles = runCatching { tileCache.stats() }.getOrNull()
            extras.update { it.copy(cache = usage, tiles = tiles, diagnostics = PerformanceMetrics.snapshot()) }
        }
    }

    fun cleanupCaches() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { cacheManager.enforceLimits() } }
            scheduler.scheduleCacheCleanup()
            extras.update { it.copy(message = "Cache limits enforced. Obsolete thumbnails and temporary audio were removed.") }
            refreshStats()
        }
    }

    fun clearCaches() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) { runCatching { cacheManager.clearAll() }.getOrDefault(0L) }
            extras.update { it.copy(message = "Cleared ${Formats.bytes(freed)} of temporary caches. Annotations, bookmarks, reading progress and preferences were kept.") }
            refreshStats()
        }
    }

    fun resetDiagnostics() {
        PerformanceMetrics.reset()
        refreshStats()
    }

    fun dismissMessage() {
        extras.update { it.copy(message = null) }
    }

    fun setThemeMode(mode: ThemeMode) = launchPref { preferences.setThemeMode(mode) }
    fun setReaderTheme(theme: ReaderTheme) = launchPref { preferences.setReaderTheme(theme) }
    fun setDefaultViewerMode(mode: ViewerMode) = launchPref { preferences.setDefaultViewerMode(mode) }
    fun setDefaultSort(sort: LibrarySort) = launchPref { preferences.setDefaultSort(sort) }
    fun setEnglishVariant(language: SpeechLanguage) = launchPref { preferences.setEnglishVariant(language) }
    fun setTtsBackend(backend: TtsBackendType) = launchPref { preferences.setTtsBackend(backend) }
    fun setAutoContinue(enabled: Boolean) = launchPref { preferences.setAutoContinue(enabled) }
    fun setTtsSpeed(speed: Float) = launchPref { preferences.setTtsSpeed(speed) }
    fun setPreferredVoice(language: SpeechLanguage, voiceName: String?) = launchPref { preferences.setPreferredVoice(language, voiceName) }
    fun setPreferredGender(language: SpeechLanguage, gender: VoiceGender) = launchPref { preferences.setPreferredGender(language, gender) }
    fun setPreferPdfium(prefer: Boolean) = launchPref { preferences.setPreferPdfium(prefer) }
    fun setSpatialPreferences(value: SpatialPreferences) = launchPref { preferences.setSpatialPreferences(value) }

    private fun launchPref(block: suspend () -> Unit) {
        viewModelScope.launch { runCatching { block() } }
    }
}

private fun openSystemTtsSettings(context: Context): Boolean {
    val intents = listOf(
        Intent("com.android.settings.TTS_SETTINGS"),
        Intent(android.provider.Settings.ACTION_SETTINGS),
    )
    for (intent in intents) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: Throwable) {
            // try the next one
        }
    }
    return false
}

private fun installVoiceData(context: Context): Boolean {
    val intents = listOf(
        Intent("android.speech.tts.engine.INSTALL_TTS_DATA"),
        Intent("com.android.settings.TTS_SETTINGS"),
    )
    for (intent in intents) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: Throwable) {
            // try the next one
        }
    }
    return false
}

@Composable
fun SettingsRoute(
    onOpenAllAnnotations: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SettingsScreen(
        state = state,
        onThemeMode = viewModel::setThemeMode,
        onReaderTheme = viewModel::setReaderTheme,
        onViewerMode = viewModel::setDefaultViewerMode,
        onSort = viewModel::setDefaultSort,
        onEnglishVariant = viewModel::setEnglishVariant,
        onBackend = viewModel::setTtsBackend,
        onAutoContinue = viewModel::setAutoContinue,
        onSpeed = viewModel::setTtsSpeed,
        onPreferredVoice = viewModel::setPreferredVoice,
        onPreferredGender = viewModel::setPreferredGender,
        onPreferPdfium = viewModel::setPreferPdfium,
        onSpatialPrefs = viewModel::setSpatialPreferences,
        onRefreshVoices = viewModel::refreshVoices,
        onRefreshStats = viewModel::refreshStats,
        onCleanupCaches = viewModel::cleanupCaches,
        onClearCaches = viewModel::clearCaches,
        onResetDiagnostics = viewModel::resetDiagnostics,
        onDismissMessage = viewModel::dismissMessage,
        onOpenTtsSettings = { openSystemTtsSettings(context) },
        onInstallVoiceData = { installVoiceData(context) },
        onOpenAllAnnotations = onOpenAllAnnotations,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onThemeMode: (ThemeMode) -> Unit,
    onReaderTheme: (ReaderTheme) -> Unit,
    onViewerMode: (ViewerMode) -> Unit,
    onSort: (LibrarySort) -> Unit,
    onEnglishVariant: (SpeechLanguage) -> Unit,
    onBackend: (TtsBackendType) -> Unit,
    onAutoContinue: (Boolean) -> Unit,
    onSpeed: (Float) -> Unit,
    onPreferredVoice: (SpeechLanguage, String?) -> Unit,
    onPreferredGender: (SpeechLanguage, VoiceGender) -> Unit,
    onPreferPdfium: (Boolean) -> Unit,
    onSpatialPrefs: (SpatialPreferences) -> Unit,
    onRefreshVoices: () -> Unit,
    onRefreshStats: () -> Unit,
    onCleanupCaches: () -> Unit,
    onClearCaches: () -> Unit,
    onResetDiagnostics: () -> Unit,
    onDismissMessage: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onInstallVoiceData: () -> Unit,
    onOpenAllAnnotations: () -> Unit,
) {
    var voicePickerFor by remember { mutableStateOf<SpeechLanguage?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val prefs = state.prefs

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings", fontWeight = FontWeight.SemiBold) }) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            state.message?.let { msg ->
                item(key = "message") {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = onDismissMessage) { Text("OK") }
                        }
                    }
                }
            }

            // ---------------- Appearance
            item { SettingsSection("Appearance") }
            item {
                SettingsCard {
                    Label("Theme")
                    ChipRow(options = ThemeMode.entries.map { it to it.label }, selected = prefs.themeMode, onSelect = onThemeMode)
                    Spacer(Modifier.height(10.dp))
                    Label("PDF page appearance (display only, the file is never modified)")
                    ChipRow(options = ReaderTheme.entries.map { it to it.label }, selected = prefs.readerTheme, onSelect = onReaderTheme)
                    Spacer(Modifier.height(10.dp))
                    Label("Default reading mode")
                    ChipRow(options = ViewerMode.entries.map { it to it.label }, selected = prefs.defaultViewerMode, onSelect = onViewerMode)
                    Spacer(Modifier.height(10.dp))
                    Label("Default library sort")
                    ChipRow(options = LibrarySort.entries.map { it to it.label }, selected = prefs.defaultSort, onSelect = onSort)
                }
            }

            // ---------------- Spatial reading
            item { SettingsSection("Spatial reading") }
            item {
                SettingsCard {
                    val sp = prefs.spatial
                    Label("Reading mode")
                    ChipRow(options = ReadingMode.entries.map { it to it.label }, selected = sp.readingMode, onSelect = { onSpatialPrefs(sp.copy(readingMode = it)) })
                    Spacer(Modifier.height(8.dp))
                    Label("Spatial navigation")
                    ChipRow(options = SpatialNavigationMode.entries.map { it to it.label }, selected = sp.navigationMode, onSelect = { onSpatialPrefs(sp.copy(navigationMode = it)) })
                    Spacer(Modifier.height(8.dp))
                    Label("Physical tracking")
                    ChipRow(options = PhysicalTrackingMode.entries.map { it to it.label }, selected = sp.trackingMode, onSelect = { onSpatialPrefs(sp.copy(trackingMode = it)) })
                    Text("Automatic uses ARCore 6-DoF world tracking in AR and 3-DoF orientation tracking in camera-less virtual mode. Simulated software locomotion is never reported as physical movement.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SettingsCard {
                    val sp = prefs.spatial
                    Label("Spatial document")
                    ChipRow(options = SpatialLayoutMode.entries.map { it to it.label }, selected = sp.layoutMode, onSelect = { onSpatialPrefs(sp.copy(layoutMode = it)) })
                    Spacer(Modifier.height(8.dp))
                    Label("Page arrangement")
                    ChipRow(options = SpatialArrangement.entries.map { it to it.label }, selected = sp.arrangement, onSelect = { onSpatialPrefs(sp.copy(arrangement = it)) })
                    Spacer(Modifier.height(8.dp))
                    Label("Page posture")
                    ChipRow(options = PagePosture.entries.map { it to it.label }, selected = sp.pagePosture, onSelect = { onSpatialPrefs(sp.copy(pagePosture = it)) })
                    Spacer(Modifier.height(8.dp))
                    Label("Page orientation")
                    ChipRow(options = PageOrientation.entries.map { it to it.label }, selected = sp.pageOrientation, onSelect = { onSpatialPrefs(sp.copy(pageOrientation = it)) })
                    Spacer(Modifier.height(8.dp))
                    SpatialSlider("Default reading distance: ${String.format(Locale.US, "%.2f", sp.defaultDistanceMeters)} m", sp.defaultDistanceMeters, 0.35f..4f) {
                        onSpatialPrefs(sp.copy(defaultDistanceMeters = it))
                    }
                    SpatialSlider("Default page height: ${String.format(Locale.US, "%.2f", sp.defaultHeightMeters)} m", sp.defaultHeightMeters, 0.2f..2f) {
                        onSpatialPrefs(sp.copy(defaultHeightMeters = it))
                    }
                    SpatialSlider("Page scale: ${String.format(Locale.US, "%.2f", sp.pageScale)}×", sp.pageScale, 0.25f..3f) {
                        onSpatialPrefs(sp.copy(pageScale = it))
                    }
                }
            }
            item {
                SettingsCard {
                    val sp = prefs.spatial
                    Label("Rotation 360°")
                    SpatialSlider("Degrees per page: ${sp.degreesPerPage.toInt()}°", sp.degreesPerPage, 10f..180f) {
                        onSpatialPrefs(sp.copy(degreesPerPage = it))
                    }
                    SpatialSlider("Rotation sensitivity: ${String.format(Locale.US, "%.2f", sp.rotationSensitivity)}×", sp.rotationSensitivity, 0.25f..2f) {
                        onSpatialPrefs(sp.copy(rotationSensitivity = it))
                    }
                    SpatialSlider("Movement speed: ${String.format(Locale.US, "%.2f", sp.navigationSpeed)}×", sp.navigationSpeed, 0.25f..3f) {
                        onSpatialPrefs(sp.copy(navigationSpeed = it))
                    }
                    SpatialSlider("Transition duration: ${sp.transitionDurationMs} ms", sp.transitionDurationMs.toFloat(), 0f..1000f) {
                        onSpatialPrefs(sp.copy(transitionDurationMs = it.toInt()))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Haptic feedback", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = sp.hapticFeedback, onCheckedChange = { onSpatialPrefs(sp.copy(hapticFeedback = it)) })
                    }
                    Text("Calibration and recentring are available inside the spatial menu without changing the current page.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SettingsCard {
                    val sp = prefs.spatial
                    Label("Spatial interface")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Show spatial menu", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = sp.menuVisible, onCheckedChange = { onSpatialPrefs(sp.copy(menuVisible = it)) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Contextual controls", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = sp.contextualControls, onCheckedChange = { onSpatialPrefs(sp.copy(contextualControls = it)) })
                    }
                    Label("Menu position")
                    ChipRow(options = SpatialMenuPosition.entries.map { it to it.label }, selected = sp.menuPosition, onSelect = { onSpatialPrefs(sp.copy(menuPosition = it)) })
                    Spacer(Modifier.height(6.dp))
                    Label("Recentre behaviour")
                    ChipRow(options = RecenterBehavior.entries.map { it to it.label }, selected = sp.recenterBehavior, onSelect = { onSpatialPrefs(sp.copy(recenterBehavior = it)) })
                    Spacer(Modifier.height(6.dp))
                    Label("Virtual background")
                    ChipRow(options = SpatialBackground.entries.map { it to it.label }, selected = sp.background, onSelect = { onSpatialPrefs(sp.copy(background = it)) })
                }
            }

            // ---------------- PDF engine
            item { SettingsSection("PDF engine") }
            item {
                SettingsCard {
                    Label("Rendering backend")
                    EngineOption(
                        title = "PDFium (preferred)",
                        subtitle = "Faster rendering with full PDFium features. Falls back automatically to the platform renderer if the native library or the file is rejected.",
                        selected = prefs.preferPdfium,
                        onClick = { onPreferPdfium(true) },
                    )
                    EngineOption(
                        title = "Platform PdfRenderer",
                        subtitle = "Android's built-in renderer. No native library; used automatically as fallback.",
                        selected = !prefs.preferPdfium,
                        onClick = { onPreferPdfium(false) },
                    )
                    val tiles = state.tileStats
                    if (tiles != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Tile cache: L1 ${Formats.bytes(tiles.l1Bytes)} · L2 ${Formats.bytes(tiles.l2Bytes)} · previews ${Formats.bytes(tiles.previewBytes)} · hit rate ${(tiles.hitRate * 100).toInt()}% (L1 ${tiles.l1Hits}, L2 ${tiles.l2Hits}, misses ${tiles.misses})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // ---------------- TTS
            item { SettingsSection("Reading aloud (text-to-speech)") }
            item {
                SettingsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Label("Speech engine")
                            val statusText = when {
                                state.loadingVoices -> "Checking…"
                                state.engineAvailable == false -> "No TTS engine available"
                                state.engineAvailable == true -> "Available · ${state.voices.size} voice(s)" + (state.enginePackage?.let { " · $it" } ?: "")
                                else -> "Unknown"
                            }
                            Text(statusText, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = onRefreshVoices) { Text("Check again") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenTtsSettings) { Text("System TTS settings") }
                        if (state.engineAvailable == false || state.voices.none { it.language == "pt" && it.region == "PT" }) {
                            OutlinedButton(onClick = onInstallVoiceData) { Text("Install voice data") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Label("Playback backend")
                    TtsBackendType.entries.forEach { backend ->
                        EngineOption(
                            title = backend.label,
                            subtitle = backend.description,
                            selected = prefs.ttsBackend == backend,
                            onClick = { onBackend(backend) },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Label("English variant")
                    ChipRow(
                        options = listOf(SpeechLanguage.EN_US to "English (US)", SpeechLanguage.EN_GB to "English (UK)"),
                        selected = prefs.englishVariant,
                        onSelect = onEnglishVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Label("Automatic continuation")
                            Text("After a document finishes, continue with the next unfinished document from your recent list.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = prefs.autoContinue, onCheckedChange = onAutoContinue)
                    }
                    Spacer(Modifier.height(8.dp))
                    var speed by remember(prefs.ttsSpeed) { mutableStateOf(prefs.ttsSpeed) }
                    Label("Default speed: ${String.format(Locale.US, "%.2f", speed)}×")
                    Slider(value = speed, onValueChange = { speed = it }, onValueChangeFinished = { onSpeed(speed) }, valueRange = 0.5f..2.5f, steps = 7)
                }
            }
            if (state.voices.none { it.language == "pt" && it.region == "PT" } && state.engineAvailable == true) {
                item(key = "pt-warning") {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("No European Portuguese (pt-PT) voice is installed", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Portuguese documents need a pt-PT voice. Brazilian Portuguese (pt-BR) voices are intentionally not used and no other language is substituted. Install Portuguese (Portugal) voice data from the system TTS settings.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            for (language in SpeechLanguage.entries) {
                item(key = "voice-${language.tag}") {
                    VoiceLanguageCard(
                        language = language,
                        prefs = prefs,
                        voices = state.voices,
                        engineAvailable = state.engineAvailable == true,
                        onPreferredGender = { gender -> onPreferredGender(language, gender) },
                        onChooseVoice = { voicePickerFor = language },
                    )
                }
            }

            // ---------------- Annotations
            item { SettingsSection("Annotations") }
            item {
                SettingsCard {
                    Text("Highlights and notes are stored in the local database; original PDFs are never modified.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onOpenAllAnnotations) { Text("Browse all annotations") }
                }
            }

            // ---------------- Storage
            item { SettingsSection("Storage & temporary caches") }
            item {
                SettingsCard {
                    val usage = state.cacheUsage
                    Text(
                        if (usage != null) {
                            "Thumbnails ${Formats.bytes(usage.thumbnailsBytes)} · PDF work copies ${Formats.bytes(usage.workFilesBytes)} · TTS audio ${Formats.bytes(usage.ttsAudioBytes)} · total ${Formats.bytes(usage.totalBytes)}"
                        } else {
                            "Calculating cache usage…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Clearing caches never deletes annotations, bookmarks, reading progress, documents or folder permissions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onCleanupCaches) { Text("Enforce limits") }
                        OutlinedButton(onClick = { confirmClear = true }) { Text("Clear caches") }
                    }
                }
            }

            // ---------------- Diagnostics
            item { SettingsSection("Diagnostics") }
            item {
                SettingsCard {
                    Text("Measured on this device since the app started (no synthetic values).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    if (state.diagnostics.isEmpty()) {
                        Text("No measurements recorded yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            for ((key, value) in state.diagnostics) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text(key, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                                    Text(value, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRefreshStats) { Text("Refresh") }
                        OutlinedButton(onClick = onResetDiagnostics) { Text("Reset") }
                    }
                }
            }

            item {
                Text(
                    "PDF Reader · Offline-first: PDF rendering, OCR, text-to-speech, structure detection, search and spatial reading run entirely on this device. No network permission is requested.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                )
            }
        }
    }

    voicePickerFor?.let { language ->
        VoicePickerDialog(
            language = language,
            voices = state.voices,
            selectedVoice = prefs.voiceFor(language),
            onSelect = { voiceName -> onPreferredVoice(language, voiceName); voicePickerFor = null },
            onDismiss = { voicePickerFor = null },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear temporary caches?") },
            text = { Text("Thumbnails, temporary PDF copies used for text extraction and synthesised speech files will be deleted. Highlights, notes, bookmarks, reading positions and folder permissions are kept. Thumbnails and audio are regenerated when needed.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; onClearCaches() }) { Text("Clear caches") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SpatialSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableStateOf(value) }
    Text(label, style = MaterialTheme.typography.labelSmall)
    Slider(
        value = local.coerceIn(range.start, range.endInclusive),
        onValueChange = { local = it },
        onValueChangeFinished = { onChange(local) },
        valueRange = range,
    )
}

@Composable
private fun SettingsSection(title: String) {
    Text(
        title.uppercase(Locale.ROOT),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (value, label) ->
                    FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) })
                }
            }
        }
    }
}

@Composable
private fun EngineOption(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun VoiceLanguageCard(
    language: SpeechLanguage,
    prefs: UserPreferences,
    voices: List<TtsVoiceInfo>,
    engineAvailable: Boolean,
    onPreferredGender: (VoiceGender) -> Unit,
    onChooseVoice: () -> Unit,
) {
    val preferredVoice = prefs.voiceFor(language)
    val preferredGender = prefs.genderFor(language)
    val resolved: ResolvedVoice = if (engineAvailable) {
        VoiceResolver.resolve(voices, language, preferredVoice, preferredGender)
    } else {
        ResolvedVoice(VoiceAvailability.LANGUAGE_NOT_SUPPORTED, null, language, preferredGender)
    }
    val candidates = VoiceResolver.voicesForLanguage(voices, language)
    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(language.displayName + " (${language.tag})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val statusText = when (resolved.availability) {
                    VoiceAvailability.AVAILABLE -> "Ready: ${resolved.voice?.name ?: "voice"} · ${resolved.voice?.gender?.label ?: "Unspecified"}" + (if (resolved.voice?.requiresNetwork == true) " · network" else " · offline")
                    VoiceAvailability.LANGUAGE_NOT_SUPPORTED -> "Unavailable: no ${language.tag} voice installed"
                    VoiceAvailability.NO_LOCAL_VOICE -> "Unavailable: no offline-capable voice for the requested gender"
                    VoiceAvailability.SELECTED_VOICE_MISSING -> "Unavailable: the selected voice is no longer installed"
                }
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (resolved.isAvailable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            OutlinedButton(onClick = onChooseVoice) { Text("Choose voice") }
        }
        val auto = if (language.isPortuguese) {
            "European Portuguese only (pt-PT). Brazilian Portuguese (pt-BR) voices are never used."
        } else {
            "Matches only ${language.tag} voices; voices from other regions or languages are never substituted."
        }
        Text(auto, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Preference:", style = MaterialTheme.typography.labelMedium)
            listOf(VoiceGender.UNKNOWN to "Any", VoiceGender.MALE to "Male", VoiceGender.FEMALE to "Female").forEach { (gender, label) ->
                FilterChip(selected = preferredGender == gender, onClick = { onPreferredGender(gender) }, label = { Text(label) })
            }
        }
        if (candidates.isNotEmpty()) {
            Text(
                "Installed: " + candidates.joinToString(", ") { v ->
                    v.name + " [" + v.gender.label.lowercase(Locale.ROOT) + (if (v.requiresNetwork) ", network" else ", offline") + "]"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun VoicePickerDialog(
    language: SpeechLanguage,
    voices: List<TtsVoiceInfo>,
    selectedVoice: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val candidates = VoiceResolver.voicesForLanguage(voices, language)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${language.displayName} voice") },
        text = {
            Column {
                Row(Modifier.fillMaxWidth().clickable { onSelect(null) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selectedVoice == null, onClick = { onSelect(null) })
                    Column {
                        Text("Automatic", fontWeight = FontWeight.Medium)
                        Text("Best offline voice matching the gender preference", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
                if (candidates.isEmpty()) {
                    Text(
                        "No ${language.tag} voices are installed. Open the system TTS settings to install voice data. Other languages or regions are not offered as substitutes.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                Column(Modifier.height(260.dp).verticalScroll(rememberScrollState())) {
                    for (voice in candidates) {
                        Row(Modifier.fillMaxWidth().clickable { onSelect(voice.name) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = selectedVoice == voice.name, onClick = { onSelect(voice.name) })
                            Column {
                                Text(voice.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "${voice.localeTag} · ${voice.gender.label} · " + (if (voice.requiresNetwork) "network only (not used offline automatically)" else "on-device") + " · quality ${voice.quality}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
