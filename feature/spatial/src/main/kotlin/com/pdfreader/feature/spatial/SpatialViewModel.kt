package com.pdfreader.feature.spatial

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.AnnotationType
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.BookmarkKind
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSection
import com.pdfreader.core.common.model.HighlightColor
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.PageOrientation
import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PhysicalTrackingMode
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.model.SearchHit
import com.pdfreader.core.common.model.SearchRequest
import com.pdfreader.core.common.model.SpatialArrangement
import com.pdfreader.core.common.model.SpatialBackground
import com.pdfreader.core.common.model.SpatialLayoutMode
import com.pdfreader.core.common.model.SpatialNavigationMode
import com.pdfreader.core.common.model.SpatialPreferences
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsVoiceInfo
import com.pdfreader.core.common.model.UserActivity
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.port.AppException
import com.pdfreader.core.common.port.DocumentTextProvider
import com.pdfreader.core.common.port.TtsHighlight
import com.pdfreader.core.common.port.TtsPlaybackPort
import com.pdfreader.core.common.port.TtsPlayerSnapshot
import com.pdfreader.core.common.port.TtsVoiceCatalog
import com.pdfreader.core.common.repository.AnnotationRepository
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.SearchRepository
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfEngineException
import com.pdfreader.core.pdfengine.engine.PdfHandle
import com.pdfreader.core.pdfengine.engine.PdfPasswordProtectedException
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import com.pdfreader.core.pdfengine.tiles.TileLevel
import com.pdfreader.core.pdfengine.tiles.TileRenderController
import com.pdfreader.feature.spatial.ar.ArAvailability
import com.pdfreader.feature.spatial.ar.ArPlaneHit
import com.pdfreader.feature.spatial.navigation.DiscontinuityReason
import com.pdfreader.feature.spatial.navigation.RotationalConfig
import com.pdfreader.feature.spatial.navigation.RotationalNavigator
import com.pdfreader.feature.spatial.render.ArAnchorRequest
import com.pdfreader.feature.spatial.render.PendingHitTest
import com.pdfreader.feature.spatial.render.RenderOverlay
import com.pdfreader.feature.spatial.render.RenderPage
import com.pdfreader.feature.spatial.render.SpatialInputListener
import com.pdfreader.feature.spatial.render.SpatialPageCache
import com.pdfreader.feature.spatial.render.SpatialRenderListener
import com.pdfreader.feature.spatial.render.SpatialRenderState
import com.pdfreader.feature.spatial.scene.PageSlotKind
import com.pdfreader.feature.spatial.scene.PageTransformOverride
import com.pdfreader.feature.spatial.scene.PlacementCandidate
import com.pdfreader.feature.spatial.scene.PlacementValidator
import com.pdfreader.feature.spatial.scene.SpatialLayoutEngine
import com.pdfreader.feature.spatial.scene.SpatialLayoutRequest
import com.pdfreader.feature.spatial.scene.SpatialPicker
import com.pdfreader.feature.spatial.tracking.OrientationTracker
import com.pdfreader.feature.spatial.tracking.SpatialTrackingState
import com.pdfreader.feature.spatial.tracking.TrackingCapability
import com.pdfreader.feature.spatial.tracking.TrackingStatus
import com.pdfreader.feature.spatial.tracking.YawSample
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class RotationalUiState(
    val enabled: Boolean = false,
    val calibrated: Boolean = false,
    val residualYawDeg: Float = 0f,
    val relativeYawDeg: Float = 0f,
    val discontinuityCount: Int = 0,
    val degreesPerPage: Float = 30f,
    val transitionDurationMs: Int = 250,
)

data class SpatialUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val document: Document? = null,
    val pageCount: Int = 0,
    val currentPage: Int = 0,
    val pageAspects: Map<Int, Float> = emptyMap(),
    val mode: ReadingMode = ReadingMode.VIRTUAL_IMMERSIVE,
    val prefs: SpatialPreferences = SpatialPreferences(),
    val layoutMode: SpatialLayoutMode = SpatialLayoutMode.SINGLE_PAGE,
    val arrangement: SpatialArrangement = SpatialArrangement.STANDARD,
    val posture: PagePosture = PagePosture.WORLD_LOCKED,
    val pageOrientation: PageOrientation = PageOrientation.UPRIGHT,
    val sections: List<DocumentSection> = emptyList(),
    val annotations: List<Annotation> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val pageBlocks: Map<Int, List<TextBlock>> = emptyMap(),
    val selectedBlock: TextBlock? = null,
    val selectedBlockPage: Int? = null,
    val searchQuery: String = "",
    val searchResults: List<SearchHit> = emptyList(),
    val searchRunning: Boolean = false,
    val highlightedBlocks: Set<String> = emptySet(),
    val structureBuilding: Boolean = false,
    val structureProgress: Pair<Int, Int>? = null,
    val menuVisible: Boolean = true,
    val placementMode: Boolean = false,
    val placementPagePlaced: Boolean = true,
    val movePageMode: Boolean = false,
    val trackingStatus: TrackingStatus = TrackingStatus(),
    val rotational: RotationalUiState = RotationalUiState(),
    val sceneZoom: Float = 1f,
    val pageOverrides: Map<Int, PageTransformOverride> = emptyMap(),
    val arAvailability: ArAvailability = ArAvailability.UNKNOWN,
    val arMessage: String? = null,
    val voices: List<TtsVoiceInfo> = emptyList(),
    val followPlayback: Boolean = true,
    val toast: String? = null,
    val hapticTrigger: Int = 0,
    val readingProgressText: String = "Software locomotion: touch/gamepad moves the virtual camera (not physical tracking).",
)

@HiltViewModel
class SpatialViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context,
    private val documentRepository: DocumentRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val annotationRepository: AnnotationRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val searchRepository: SearchRepository,
    private val contentRepository: DocumentContentRepository,
    private val textProvider: DocumentTextProvider,
    private val tts: TtsPlaybackPort,
    private val voiceCatalog: TtsVoiceCatalog,
    private val preferences: PreferencesRepository,
    private val sessionManager: PdfSessionManager,
    private val engine: PdfEngine,
    private val coordinator: com.pdfreader.core.common.model.ProcessingCoordinator,
    private val tileController: TileRenderController,
    val pageCache: SpatialPageCache,
    val arSessionManager: com.pdfreader.feature.spatial.ar.ArSessionManager,
) : ViewModel() {

    val documentId: String = savedStateHandle.get<String>("documentId") ?: ""
    private val startPageArg: Int = savedStateHandle.get<Int>("page") ?: 0
    private val modeArg: String = savedStateHandle.get<String>("mode") ?: "virtual"

    private val _state = MutableStateFlow(
        SpatialUiState(
            mode = if (modeArg.equals("ar", ignoreCase = true)) ReadingMode.AR else ReadingMode.VIRTUAL_IMMERSIVE,
            placementPagePlaced = !modeArg.equals("ar", ignoreCase = true),
            placementMode = modeArg.equals("ar", ignoreCase = true),
        ),
    )
    val state: StateFlow<SpatialUiState> = _state.asStateFlow()

    val renderState = SpatialRenderState()
    val trackingState = SpatialTrackingState()
    val ttsSnapshot: StateFlow<TtsPlayerSnapshot> = tts.snapshot
    val ttsHighlight: StateFlow<TtsHighlight?> = tts.highlight

    private sealed interface RenderEvent {
        data class Yaw(val sample: YawSample) : RenderEvent
        data class Status(val status: TrackingStatus) : RenderEvent
        data class ArHit(val hit: ArPlaneHit) : RenderEvent
        data class Anchor(val ok: Boolean, val message: String?) : RenderEvent
    }

    private val renderEvents = Channel<RenderEvent>(Channel.UNLIMITED)

    val renderListener = object : SpatialRenderListener {
        override fun onYawSample(sample: YawSample) {
            renderEvents.trySend(RenderEvent.Yaw(sample))
        }

        override fun onTrackingStatus(status: TrackingStatus) {
            renderEvents.trySend(RenderEvent.Status(status))
        }

        override fun onArHitResult(hit: ArPlaneHit) {
            renderEvents.trySend(RenderEvent.ArHit(hit))
        }

        override fun onArAnchorCreated(success: Boolean, message: String?) {
            renderEvents.trySend(RenderEvent.Anchor(success, message))
        }
    }

    val inputListener = object : SpatialInputListener {
        override fun onTapNdc(ndcX: Float, ndcY: Float) = this@SpatialViewModel.onTapNdc(ndcX, ndcY)
        override fun onSwipeNdc(dxNdc: Float, dyNdc: Float) = this@SpatialViewModel.onSwipeNdc(dxNdc, dyNdc)
        override fun onDragNdc(dxNdc: Float, dyNdc: Float) = this@SpatialViewModel.onDragNdc(dxNdc, dyNdc)
        override fun onPinch(scaleFactor: Float) = this@SpatialViewModel.onPinch(scaleFactor)
        override fun onTwoFingerRotate(angleDeltaDegrees: Float) =
            this@SpatialViewModel.onTwoFingerRotate(angleDeltaDegrees)
        override fun onGamepadMove(x: Float, y: Float) = this@SpatialViewModel.onGamepadMove(x, y)
        override fun onPageStep(delta: Int) = this@SpatialViewModel.onPageStep(delta)
        override fun onToggleMenu() {
            val visible = !_state.value.menuVisible
            _state.update { it.copy(menuVisible = visible) }
            updateSpatialPrefs { it.copy(menuVisible = visible) }
        }
    }

    private var handle: PdfHandle? = null
    private var currentPage = 0
    private var renderJob: Job? = null
    private var prefetchJob: Job? = null
    private var searchJob: Job? = null
    private var prefsInitialised = false
    private var releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val progressUpdates = Channel<Int>(Channel.CONFLATED)
    private val releaseScopeJob: Job? = null

    private var orientationTracker: OrientationTracker? = null
    private var sensorsStarted = false
    private var latestYawDeg: Float? = null
    private var latestYawTimestampNanos: Long = 0L
    private var workspacePose = com.pdfreader.feature.spatial.math.Pose()
    private var workspaceInitialised = false
    private var navigator: RotationalNavigator? = null
    private var pendingCalibration = false
    private var lastTrackingActive = false

    private val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    init {
        coordinator.setActivity(UserActivity.VIEWING_PAGE)
        releaseScope.launch {
            for (page in progressUpdates) persistProgress(page)
        }
        viewModelScope.launch { collectRenderEvents() }
        viewModelScope.launch {
            tts.highlight.collect { highlight ->
                rebuildOverlays()
                val hl = highlight
                if (hl != null && hl.documentId == documentId && _state.value.followPlayback && hl.pageIndex != currentPage) {
                    goToPage(hl.pageIndex, wrap = false, syncNavigator = true)
                }
            }
        }
        observeData()
        viewModelScope.launch { openDocument() }
        viewModelScope.launch { refreshVoices() }
    }

    private fun observeData() {
        viewModelScope.launch {
            combine(
                documentRepository.observeDocument(documentId),
                annotationRepository.observeForDocument(documentId),
                bookmarkRepository.observeForDocument(documentId),
                contentRepository.observeSections(documentId),
                preferences.preferences,
            ) { doc, annotations, bookmarks, sections, prefs ->
                DataBundle(doc, annotations, bookmarks, sections, prefs)
            }.collect { bundle ->
                val spatial = bundle.prefs.spatial.sanitized()
                _state.update { s ->
                    val first = !prefsInitialised
                    if (first) prefsInitialised = true
                    s.copy(
                        document = bundle.document ?: s.document,
                        annotations = bundle.annotations,
                        bookmarks = bundle.bookmarks,
                        sections = bundle.sections,
                        prefs = spatial,
                        followPlayback = bundle.prefs.followPlayback,
                        layoutMode = spatial.layoutMode,
                        arrangement = spatial.arrangement,
                        posture = spatial.pagePosture,
                        pageOrientation = spatial.pageOrientation,
                        menuVisible = spatial.menuVisible,
                        rotational = s.rotational.copy(
                            degreesPerPage = spatial.degreesPerPage,
                            transitionDurationMs = spatial.transitionDurationMs,
                            enabled = spatial.navigationMode == SpatialNavigationMode.ROTATIONAL_360,
                        ),
                    )
                }
                applyPrefsToScene(spatial)
                rebuildScene()
                rebuildOverlays()
            }
        }
    }

    private data class DataBundle(
        val document: Document?,
        val annotations: List<Annotation>,
        val bookmarks: List<Bookmark>,
        val sections: List<DocumentSection>,
        val prefs: com.pdfreader.core.common.model.UserPreferences,
    )

    private suspend fun openDocument() {
        try {
            val doc = documentRepository.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found in the library.") }
                return
            }
            if (!doc.accessible) {
                _state.update {
                    it.copy(
                        loading = false,
                        document = doc,
                        error = "This document is no longer accessible. Its folder permission may have been revoked or the file was moved.",
                    )
                }
                return
            }
            val h = sessionManager.acquire(documentId, doc.uri)
            handle = h
            if (doc.pageCount != null && doc.pageCount != h.pageCount) {
                contentRepository.deleteDerivedData(doc.id)
                documentRepository.updateDocument(
                    doc.copy(
                        pageCount = h.pageCount,
                        structureAt = null,
                        lastIndexedAt = null,
                        indexingState = IndexingState.NONE,
                        thumbnailPath = null,
                        textLayerAvailable = null,
                    ),
                )
                readingProgressRepository.saveProgress(ReadingProgress(doc.id, 0, 0f, null, System.currentTimeMillis()))
            } else if (doc.pageCount == null || (doc.title == null && h.metadata.title != null)) {
                runCatching {
                    documentRepository.updatePdfInfo(doc.id, h.pageCount, doc.title ?: h.metadata.title, doc.author ?: h.metadata.author)
                }
            }
            runCatching { documentRepository.markOpened(doc.id) }
            val progress = runCatching { readingProgressRepository.getProgress(doc.id) }.getOrNull()
            val initialPage = (if (startPageArg > 0) startPageArg else (progress?.pageIndex ?: 0))
                .coerceIn(0, (h.pageCount - 1).coerceAtLeast(0))
            currentPage = initialPage
            val initialMode = _state.value.mode
            _state.update {
                it.copy(
                    loading = false,
                    document = doc.copy(pageCount = h.pageCount),
                    pageCount = h.pageCount,
                    currentPage = initialPage,
                )
            }
            renderState.documentId = documentId
            renderState.mode = initialMode
            if (initialMode == ReadingMode.AR) {
                renderState.placementMode = true
                renderState.arPreviewDistanceMeters = _state.value.prefs.defaultDistanceMeters
            } else if (latestYawDeg != null) {
                workspacePose = com.pdfreader.feature.spatial.math.Pose(
                    position = trackingState.locomotionPosition,
                    orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(latestYawDeg ?: 0f, 0f, 0f),
                )
                workspaceInitialised = true
            }
            applyPrefsToScene(_state.value.prefs)
            ensureNavigator()
            applyWorkspaceToRender()
            ensurePageInfo(initialPage)
            ensurePageBlocks(initialPage, allowOcr = true)
            if (initialMode == ReadingMode.AR) {
                renderState.placementMode = true
                _state.update { it.copy(placementMode = true, placementPagePlaced = false) }
            }
            rebuildScene()
            scheduleWindowRender()
            viewModelScope.launch { buildStructureIfNeeded() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PdfPasswordProtectedException) {
            _state.update { it.copy(loading = false, error = e.message ?: "This PDF is password protected.") }
        } catch (e: PdfEngineException) {
            _state.update { it.copy(loading = false, error = e.message ?: "The document could not be opened.") }
        } catch (e: AppException) {
            _state.update { it.copy(loading = false, error = e.message ?: "The document is not accessible.") }
        } catch (e: Throwable) {
            _state.update { it.copy(loading = false, error = "The document could not be opened: ${e.message}") }
        }
    }

    private suspend fun buildStructureIfNeeded() {
        val doc = runCatching { documentRepository.getDocument(documentId) }.getOrNull() ?: return
        if (doc.structureAt != null) return
        _state.update { it.copy(structureBuilding = true) }
        try {
            textProvider.ensureStructure(documentId, Priority.P4, allowOcr = false) { done, total ->
                _state.update { it.copy(structureProgress = done to total) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Background enhancement.
        } finally {
            _state.update { it.copy(structureBuilding = false, structureProgress = null) }
        }
    }

    fun buildStructureNow() {
        if (_state.value.structureBuilding) return
        viewModelScope.launch { buildStructureIfNeeded() }
    }

    // ------------------------------------------------------------------ lifecycle / sensors

    fun startSensors() {
        if (_state.value.mode != ReadingMode.VIRTUAL_IMMERSIVE) return
        if (sensorsStarted) return
        val tracker = orientationTracker ?: OrientationTracker(
            context = appContext,
            state = trackingState,
            onYawSample = { renderEvents.trySend(RenderEvent.Yaw(it)) },
            onStatus = { renderEvents.trySend(RenderEvent.Status(it)) },
        ).also { orientationTracker = it }
        sensorsStarted = true
        tracker.start()
    }

    fun stopSensors() {
        if (!sensorsStarted) return
        sensorsStarted = false
        orientationTracker?.stop()
    }

    fun onHostPause() {
        navigator?.pause()
        saveProgressNow()
        stopSensors()
    }

    fun onHostResume(mode: ReadingMode) {
        if (mode == ReadingMode.VIRTUAL_IMMERSIVE) {
            startSensors()
            val yaw = latestYawDeg
            if (yaw != null) {
                navigator?.resume(yaw, android.os.SystemClock.elapsedRealtimeNanos())
            }
        }
    }

    private fun applyPrefsToScene(prefs: SpatialPreferences) {
        renderState.background = prefs.background
        renderState.posture = prefs.pagePosture
        renderState.arPreviewDistanceMeters = prefs.defaultDistanceMeters
        renderState.movePageMode = _state.value.movePageMode
        navigator?.let { nav ->
            nav.updateConfig(rotationalConfig(prefs))
            nav.setPageCount(_state.value.pageCount)
        }
        if (prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360) {
            ensureNavigator()
        } else {
            navigator?.setEnabled(false)
            navigator = null
            _state.update {
                it.copy(
                    rotational = it.rotational.copy(enabled = false, calibrated = false, residualYawDeg = 0f, relativeYawDeg = 0f),
                )
            }
        }
    }

    private fun rotationalConfig(prefs: SpatialPreferences) = RotationalConfig(
        degreesPerPage = prefs.degreesPerPage,
        sensitivity = prefs.rotationSensitivity,
        debounceMs = 120L,
        transitionMs = prefs.transitionDurationMs,
    )

    private fun ensureNavigator() {
        val s = _state.value
        if (s.prefs.navigationMode != SpatialNavigationMode.ROTATIONAL_360) return
        if (navigator == null) {
            navigator = RotationalNavigator(currentPage, s.pageCount, rotationalConfig(s.prefs))
        }
        navigator?.setEnabled(true)
        navigator?.updateConfig(rotationalConfig(s.prefs))
        navigator?.setPageCount(s.pageCount)
        val yaw = latestYawDeg
        if (yaw != null && navigator?.calibrated == false) {
            navigator?.calibrate(yaw, latestYawTimestampNanos)
            if (pendingCalibration) pendingCalibration = false
        }
        _state.update {
            it.copy(
                rotational = it.rotational.copy(
                    enabled = true,
                    calibrated = navigator?.calibrated == true,
                    degreesPerPage = s.prefs.degreesPerPage,
                    transitionDurationMs = s.prefs.transitionDurationMs,
                ),
            )
        }
    }

    // ------------------------------------------------------------------ render events

    private suspend fun collectRenderEvents() {
        for (event in renderEvents) {
            when (event) {
                is RenderEvent.Yaw -> handleYawSample(event.sample)
                is RenderEvent.Status -> handleTrackingStatus(event.status)
                is RenderEvent.ArHit -> handleArHit(event.hit)
                is RenderEvent.Anchor -> handleAnchorCreated(event.ok, event.message)
            }
        }
    }

    private fun handleYawSample(sample: YawSample) {
        if (!sample.yawDegrees.isFinite()) return
        latestYawDeg = sample.yawDegrees
        latestYawTimestampNanos = sample.timestampNanos
        val s = _state.value
        if (s.mode == ReadingMode.VIRTUAL_IMMERSIVE && !workspaceInitialised) {
            workspaceInitialised = true
            workspacePose = com.pdfreader.feature.spatial.math.Pose(
                position = trackingState.locomotionPosition,
                orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(sample.yawDegrees, 0f, 0f),
            )
            applyWorkspaceToRender()
            navigator?.let { nav ->
                if (s.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360) {
                    nav.calibrate(sample.yawDegrees, sample.timestampNanos)
                }
            }
            rebuildScene()
        }
        if (s.prefs.navigationMode != SpatialNavigationMode.ROTATIONAL_360) return
        val nav = navigator ?: return
        if (!nav.enabled || nav.paused || nav.trackingLost) return
        val wasCalibrated = _state.value.rotational.calibrated
        val update = nav.onYawSample(sample.yawDegrees, sample.timestampNanos)
        if (update.calibrated && !wasCalibrated) {
            _state.update { it.copy(rotational = it.rotational.copy(enabled = true, calibrated = true)) }
        }
        if (update.discontinuity) {
            _state.update {
                it.copy(
                    rotational = it.rotational.copy(
                        calibrated = update.calibrated,
                        discontinuityCount = nav.discontinuityCount,
                    ),
                )
            }
        }
        if (update.pageChanged) {
            onRotationalStep(update.currentPage, update.deltaSteps, sample.yawDegrees)
        }
    }

    private fun onRotationalStep(targetPage: Int, deltaSteps: Int, yawAtStepDeg: Float) {
        val n = _state.value.pageCount
        if (n <= 0) return
        currentPage = ((targetPage % n) + n) % n
        _state.update {
            it.copy(
                currentPage = currentPage,
                selectedBlock = null,
                selectedBlockPage = null,
                hapticTrigger = if (deltaSteps != 0) it.hapticTrigger + 1 else it.hapticTrigger,
                rotational = it.rotational.copy(
                    enabled = true,
                    calibrated = navigator?.calibrated == true,
                    residualYawDeg = navigator?.residualYawDeg ?: 0f,
                    relativeYawDeg = navigator?.relativeYawDeg ?: 0f,
                    discontinuityCount = navigator?.discontinuityCount ?: it.rotational.discontinuityCount,
                ),
            )
        }
        progressUpdates.trySend(currentPage)
        ensurePageInfo(currentPage)
        ensurePageBlocks(currentPage, allowOcr = true)
        if (_state.value.mode == ReadingMode.VIRTUAL_IMMERSIVE) {
            // The new current page becomes the forward-facing reading position.
            workspaceInitialised = true
            workspacePose = com.pdfreader.feature.spatial.math.Pose(
                position = workspacePose.position,
                orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(yawAtStepDeg, 0f, 0f),
            )
            applyWorkspaceToRender()
        } else if (_state.value.mode == ReadingMode.AR) {
            recenterInFrontOfCamera(anchor = true, updateWorkspace = true)
        }
        rebuildScene()
        scheduleWindowRender()
    }

    private fun handleTrackingStatus(status: TrackingStatus) {
        val wasActive = lastTrackingActive
        lastTrackingActive = status.active
        _state.update { it.copy(trackingStatus = status) }
        val nav = navigator
        if (nav != null && _state.value.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360) {
            if (wasActive && !status.active) {
                nav.onTrackingLost()
            } else if (!wasActive && status.active) {
                val yaw = latestYawDeg
                if (yaw != null) nav.onTrackingRegained(yaw, android.os.SystemClock.elapsedRealtimeNanos())
            }
        }
        if (!status.active && _state.value.mode == ReadingMode.AR) {
            // Preserve page state; no navigation change.
        }
    }

    private fun handleArHit(hit: ArPlaneHit) {
        if (!hit.valid) {
            _state.update { it.copy(toast = hit.reason ?: "Placement is not valid here.") }
            return
        }
        val s = _state.value
        val aspect = s.pageAspects[currentPage] ?: 1.414f
        val pageHeight = (s.prefs.defaultHeightMeters * s.prefs.pageScale * 1f).coerceAtLeast(0.05f)
        val candidate = PlacementCandidate(
            surfacePosition = hit.position,
            surfaceNormal = hit.normal,
            tracking = hit.tracking,
            distanceMeters = hit.distanceMeters,
        )
        val cameraPos = trackingState.cameraPose().position
        val validation = PlacementValidator.validate(candidate, pageHeight, cameraPos)
        if (!validation.valid || validation.pageCenter == null) {
            _state.update { it.copy(toast = validation.reason ?: "Placement is not valid here.") }
            return
        }
        val pageCenter = validation.pageCenter
        val dx = pageCenter.x - cameraPos.x
        val dz = pageCenter.z - cameraPos.z
        val horizontal = hypot(dx.toDouble(), dz.toDouble()).toFloat()
        val yawDeg = if (horizontal > 0.05f) {
            Math.toDegrees(atan2(dx.toDouble(), -dz.toDouble())).toFloat()
        } else {
            trackingState.liveYawDegrees()
        }
        val distance = horizontal.coerceAtLeast(0.25f)
        workspaceInitialised = true
        workspacePose = com.pdfreader.feature.spatial.math.Pose(
            position = com.pdfreader.feature.spatial.math.Vec3(cameraPos.x, pageCenter.y, cameraPos.z),
            orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(yawDeg, 0f, 0f),
        )
        applyWorkspaceToRender()
        renderState.arAnchorRequest = ArAnchorRequest(
            pageCenter = pageCenter,
            workspaceYawDeg = yawDeg,
            distanceMeters = distance,
            heightOffsetMeters = 0f,
        )
        _state.update {
            it.copy(
                placementMode = false,
                placementPagePlaced = true,
                pageOverrides = it.pageOverrides - currentPage,
                toast = "Page anchored on the detected surface.",
            )
        }
        rebuildScene()
    }

    private fun handleAnchorCreated(success: Boolean, message: String?) {
        if (!success) {
            _state.update { it.copy(toast = message ?: "Could not anchor the page.", placementPagePlaced = false, placementMode = true) }
        }
    }

    // ------------------------------------------------------------------ scene / layout

    private fun applyWorkspaceToRender() {
        renderState.workspacePose = workspacePose
    }

    private fun currentLayoutRequest(s: SpatialUiState = _state.value): SpatialLayoutRequest {
        val previewOnly = s.mode == ReadingMode.AR && !s.placementPagePlaced
        return SpatialLayoutRequest(
            currentPage = s.currentPage,
            pageCount = s.pageCount,
            aspectFor = { page -> s.pageAspects[page] ?: 1.414f },
            layoutMode = if (previewOnly) SpatialLayoutMode.SINGLE_PAGE else s.layoutMode,
            arrangement = if (previewOnly) SpatialArrangement.STANDARD else s.arrangement,
            rotationalActive = !previewOnly && s.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360,
            distanceMeters = s.prefs.defaultDistanceMeters,
            heightMeters = s.prefs.defaultHeightMeters,
            pageScale = s.prefs.pageScale,
            zoom = s.sceneZoom,
            pageOrientation = s.pageOrientation,
            degreesPerPage = s.prefs.degreesPerPage,
            ringNeighbors = 2,
        )
    }

    private fun rebuildScene() {
        val s = _state.value
        if (s.loading || s.pageCount <= 0) {
            renderState.pages = emptyList()
            renderState.overlays = emptyList()
            return
        }
        val request = currentLayoutRequest(s)
        val placements = SpatialLayoutEngine.layout(request, s.pageOverrides)
        val previewOnly = s.mode == ReadingMode.AR && !s.placementPagePlaced
        renderState.pages = placements.map { p ->
            RenderPage(
                placement = p,
                override = s.pageOverrides[p.pageIndex],
                previewInFront = previewOnly && p.slot == PageSlotKind.CURRENT,
            )
        }
        renderState.posture = s.posture
        renderState.background = s.prefs.background
        renderState.arPreviewDistanceMeters = s.prefs.defaultDistanceMeters
        renderState.documentId = documentId
        rebuildOverlays()
    }

    private fun rebuildOverlays() {
        val s = _state.value
        if (s.pageCount <= 0) {
            renderState.overlays = emptyList()
            return
        }
        val windowPages = renderState.pages.map { it.placement.pageIndex }.toSet()
        val overlays = ArrayList<RenderOverlay>()
        for (a in s.annotations) {
            if (a.pageIndex !in windowPages) continue
            when (a.type) {
                AnnotationType.HIGHLIGHT -> {
                    val c = when (a.color ?: HighlightColor.YELLOW) {
                        HighlightColor.YELLOW -> Triple(1f, 0.83f, 0.25f)
                        HighlightColor.GREEN -> Triple(0.4f, 0.85f, 0.35f)
                        HighlightColor.BLUE -> Triple(0.25f, 0.62f, 0.96f)
                        HighlightColor.RED -> Triple(0.94f, 0.33f, 0.31f)
                    }
                    for (r in a.rects) overlays.add(RenderOverlay(a.pageIndex, r, c.first, c.second, c.third, 0.38f))
                }
                AnnotationType.NOTE -> {
                    for (r in a.rects) overlays.add(RenderOverlay(a.pageIndex, r, 1f, 0.78f, 0.2f, 0.5f))
                }
            }
        }
        for (page in windowPages) {
            val blocks = s.pageBlocks[page].orEmpty()
            for (b in blocks) {
                if (b.id in s.highlightedBlocks) {
                    overlays.add(RenderOverlay(page, b.bounds, 1f, 0.72f, 0.1f, 0.35f))
                }
            }
        }
        val selected = s.selectedBlock
        val selectedPage = s.selectedBlockPage
        if (selected != null && selectedPage != null && selectedPage in windowPages) {
            overlays.add(RenderOverlay(selectedPage, selected.bounds, 0.35f, 0.68f, 1f, 0.22f))
        }
        val hl = tts.highlight.value
        if (hl != null && hl.documentId == documentId && hl.pageIndex in windowPages) {
            for (box in hl.bounds) {
                overlays.add(RenderOverlay(hl.pageIndex, box.bounds, 1f, 0.55f, 0.05f, 0.35f))
            }
        }
        renderState.overlays = overlays
    }

    private fun scheduleWindowRender() {
        val h = handle ?: return
        val s = _state.value
        if (s.pageCount <= 0) return
        val request = currentLayoutRequest(s)
        val window = SpatialLayoutEngine.windowPages(request)
        if (window.isEmpty()) return
        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            try {
                val updatedAspects = HashMap<Int, Float>(s.pageAspects)
                val resolvedAspects = HashMap<Int, Float>()
                for (p in window) {
                    val aspect = updatedAspects[p] ?: runCatching { engine.pageInfo(h, p).aspectRatio }.getOrNull()
                    if (aspect != null) {
                        resolvedAspects[p] = aspect
                        if (!updatedAspects.containsKey(p)) updatedAspects[p] = aspect
                    }
                }
                if (resolvedAspects.isNotEmpty()) {
                    _state.update { it.copy(pageAspects = updatedAspects) }
                    rebuildScene()
                }
                val current = _state.value.currentPage
                val currentAspect = updatedAspects[current] ?: 1.414f
                pageCache.load(h, current, currentAspect, CURRENT_TEXTURE_WIDTH, Priority.P1)
                for (p in window) {
                    if (p == current) continue
                    val aspect = updatedAspects[p] ?: 1.414f
                    pageCache.load(h, p, aspect, ADJACENT_TEXTURE_WIDTH, Priority.P3)
                }
                // Adjacent-page prefetch outside the current layout window.
                val prefetchPages = ArrayList<Int>()
                for (p in listOf(current - 1, current + 1)) {
                    if (p in 0 until h.pageCount && p !in window) {
                        val aspect = updatedAspects[p] ?: runCatching { engine.pageInfo(h, p).aspectRatio }.getOrNull() ?: 1.414f
                        prefetchPages.add(p)
                        pageCache.load(h, p, aspect, ADJACENT_TEXTURE_WIDTH, Priority.P3)
                    }
                }
                val keep = (window + prefetchPages).toSet()
                pageCache.dropExcept(documentId, keep)
                // Prefetch text blocks of neighbouring pages at low priority (no OCR unless current).
                for (p in prefetchPages) {
                    ensurePageBlocks(p, allowOcr = false, priority = Priority.P3)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Rendering errors are non-fatal; the page remains a placeholder.
            }
        }
    }

    private fun ensurePageInfo(page: Int) {
        val h = handle ?: return
        if (page !in 0 until h.pageCount) return
        if (_state.value.pageAspects.containsKey(page)) return
        viewModelScope.launch {
            val info = runCatching { engine.pageInfo(h, page) }.getOrNull() ?: return@launch
            _state.update { it.copy(pageAspects = it.pageAspects + (page to info.aspectRatio)) }
            rebuildScene()
        }
    }

    private fun ensurePageBlocks(page: Int, allowOcr: Boolean, priority: Priority = Priority.P1, force: Boolean = false) {
        val s = _state.value
        if (!force && s.pageBlocks.containsKey(page)) return
        if (s.loading || s.pageCount <= 0) return
        viewModelScope.launch {
            val blocks = runCatching {
                textProvider.ensurePageText(documentId, page, priority, allowOcr = allowOcr)
            }.getOrElse { emptyList() }
            _state.update { it.copy(pageBlocks = it.pageBlocks + (page to blocks)) }
            rebuildOverlays()
        }
    }

    // ------------------------------------------------------------------ page navigation

    private fun goToPage(page: Int, wrap: Boolean, syncNavigator: Boolean = true) {
        val n = _state.value.pageCount
        if (n <= 0) return
        val target = if (wrap) ((page % n) + n) % n else page.coerceIn(0, n - 1)
        if (target == currentPage) return
        currentPage = target
        _state.update { it.copy(currentPage = target, selectedBlock = null, selectedBlockPage = null) }
        if (syncNavigator) navigator?.setCurrentPage(target)
        if (_state.value.mode == ReadingMode.VIRTUAL_IMMERSIVE &&
            _state.value.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360 &&
            latestYawDeg != null
        ) {
            workspacePose = com.pdfreader.feature.spatial.math.Pose(
                position = workspacePose.position,
                orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(latestYawDeg ?: 0f, 0f, 0f),
            )
            applyWorkspaceToRender()
        }
        progressUpdates.trySend(target)
        ensurePageInfo(target)
        ensurePageBlocks(target, allowOcr = true)
        rebuildScene()
        scheduleWindowRender()
    }

    fun jumpToPage(page: Int) {
        val circular = _state.value.arrangement == SpatialArrangement.CIRCULAR ||
            _state.value.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360
        goToPage(page, wrap = circular)
    }

    fun nextPage() {
        val circular = _state.value.arrangement == SpatialArrangement.CIRCULAR ||
            _state.value.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360
        goToPage(currentPage + 1, wrap = circular)
    }

    fun previousPage() {
        val circular = _state.value.arrangement == SpatialArrangement.CIRCULAR ||
            _state.value.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360
        goToPage(currentPage - 1, wrap = circular)
    }

    fun onPageStep(delta: Int) {
        if (delta > 0) nextPage() else if (delta < 0) previousPage()
    }

    // ------------------------------------------------------------------ workspace / spatial controls

    private fun cameraPose(): com.pdfreader.feature.spatial.math.Pose = trackingState.cameraPose()

    private fun pageHeightForCurrent(): Float {
        val s = _state.value
        val ov = s.pageOverrides[currentPage]
        return (s.prefs.defaultHeightMeters * s.prefs.pageScale * s.sceneZoom * (ov?.scale ?: 1f)).coerceAtLeast(0.05f)
    }

    private fun recenterInFrontOfCamera(anchor: Boolean, updateWorkspace: Boolean) {
        val s = _state.value
        val camera = cameraPose()
        val yaw = trackingState.liveYawDegrees()
        val yawRad = Math.toRadians(yaw.toDouble())
        val forward = com.pdfreader.feature.spatial.math.Vec3(sin(yawRad).toFloat(), 0f, -cos(yawRad).toFloat())
        val distance = s.prefs.defaultDistanceMeters.coerceAtLeast(0.35f)
        val heightOffset = 0f
        val pageCenter = camera.position + forward * distance + com.pdfreader.feature.spatial.math.Vec3.UP * heightOffset
        val workspacePos = camera.position - com.pdfreader.feature.spatial.math.Vec3.UP * heightOffset
        workspacePose = com.pdfreader.feature.spatial.math.Pose(
            position = if (s.mode == ReadingMode.AR) workspacePos else trackingState.locomotionPosition,
            orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(yaw, 0f, 0f),
        )
        workspaceInitialised = true
        applyWorkspaceToRender()
        if (s.mode == ReadingMode.AR && anchor) {
            renderState.arAnchorRequest = ArAnchorRequest(
                pageCenter = pageCenter,
                workspaceYawDeg = yaw,
                distanceMeters = distance,
                heightOffsetMeters = heightOffset,
            )
        }
    }

    fun recenter() {
        val s = _state.value
        if (s.mode == ReadingMode.VIRTUAL_IMMERSIVE) {
            val yaw = if (s.prefs.recenterBehavior == com.pdfreader.core.common.model.RecenterBehavior.WORLD_FORWARD) 0f else (latestYawDeg ?: trackingState.yawDegrees)
            workspacePose = com.pdfreader.feature.spatial.math.Pose(
                position = trackingState.locomotionPosition,
                orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(yaw, 0f, 0f),
            )
            workspaceInitialised = true
            applyWorkspaceToRender()
            navigator?.let { nav ->
                if (nav.enabled && latestYawDeg != null) {
                    nav.calibrate(latestYawDeg ?: yaw, latestYawTimestampNanos)
                }
            }
        } else {
            recenterInFrontOfCamera(anchor = true, updateWorkspace = true)
        }
        rebuildScene()
        _state.update { it.copy(toast = "Recentred to the current reading position.") }
    }

    fun resetTransforms() {
        _state.update {
            it.copy(
                pageOverrides = emptyMap(),
                sceneZoom = 1f,
                toast = "Page position, rotation and size reset.",
            )
        }
        rebuildScene()
    }

    private fun updateOverride(page: Int, transform: (PageTransformOverride) -> PageTransformOverride) {
        _state.update { s ->
            val old = s.pageOverrides[page] ?: PageTransformOverride()
            val next = transform(old)
            val map = if (next.isDefault) s.pageOverrides - page else s.pageOverrides + (page to next)
            s.copy(pageOverrides = map)
        }
        rebuildScene()
    }

    fun movePage(right: Float = 0f, up: Float = 0f, forward: Float = 0f) {
        updateOverride(currentPage) { it.moved(right, up, forward) }
    }

    fun rotatePage(yaw: Float = 0f, pitch: Float = 0f, roll: Float = 0f) {
        updateOverride(currentPage) { it.rotated(yaw, pitch, roll) }
    }

    fun resizePage(factor: Float) {
        updateOverride(currentPage) { it.scaled(factor) }
    }

    fun adjustPageHeight(deltaMeters: Float) = movePage(up = deltaMeters)

    fun adjustPageDistance(deltaMeters: Float) = movePage(forward = deltaMeters)

    fun zoomBy(factor: Float) {
        _state.update { it.copy(sceneZoom = (it.sceneZoom * factor).coerceIn(0.25f, 4f)) }
        rebuildScene()
    }

    fun setSceneZoom(zoom: Float) {
        _state.update { it.copy(sceneZoom = zoom.coerceIn(0.25f, 4f)) }
        rebuildScene()
    }

    fun onPinch(scaleFactor: Float) {
        if (scaleFactor.isFinite() && scaleFactor > 0f) resizePage(scaleFactor)
    }

    fun onTwoFingerRotate(angleDeltaDegrees: Float) {
        if (angleDeltaDegrees.isFinite()) rotatePage(roll = angleDeltaDegrees)
    }

    fun onDragNdc(dxNdc: Float, dyNdc: Float) {
        if (!_state.value.movePageMode) return
        val scale = _state.value.prefs.defaultDistanceMeters.coerceIn(0.5f, 3f) * 1.2f
        movePage(right = dxNdc * scale, up = -dyNdc * scale)
    }

    fun onSwipeNdc(dxNdc: Float, dyNdc: Float) {
        val s = _state.value
        when (s.prefs.navigationMode) {
            SpatialNavigationMode.SWIPE -> {
                if (abs(dxNdc) >= abs(dyNdc)) {
                    if (dxNdc < 0f) nextPage() else previousPage()
                }
            }
            SpatialNavigationMode.DIRECTIONAL -> {
                if (s.mode == ReadingMode.VIRTUAL_IMMERSIVE) {
                    moveCameraLocomotion(right = dxNdc * 3f, forward = -dyNdc * 3f, up = 0f)
                } else {
                    _state.update { it.copy(toast = "In AR, move the device physically to change position.") }
                }
            }
            else -> Unit
        }
    }

    fun toggleMovePageMode() {
        val next = !_state.value.movePageMode
        _state.update { it.copy(movePageMode = next, toast = if (next) "Drag the page to move it." else "Page move mode off.") }
        renderState.movePageMode = next
    }

    fun togglePlacementMode() {
        val s = _state.value
        if (s.mode != ReadingMode.AR) {
            _state.update { it.copy(toast = "Placement is only available in AR reading mode.") }
            return
        }
        val next = !s.placementMode
        _state.update {
            it.copy(
                placementMode = next,
                toast = if (next) "Tap a detected floor or wall to place the page." else "Placement mode off.",
            )
        }
    }

    private fun moveCameraLocomotion(right: Float, forward: Float, up: Float) {
        val s = _state.value
        if (s.mode != ReadingMode.VIRTUAL_IMMERSIVE) {
            _state.update { it.copy(toast = "Physical movement is tracked by ARCore in AR mode.") }
            return
        }
        val amount = 0.12f * s.prefs.navigationSpeed
        val yawRad = Math.toRadians(trackingState.liveYawDegrees().toDouble())
        val fwd = com.pdfreader.feature.spatial.math.Vec3(sin(yawRad).toFloat(), 0f, -cos(yawRad).toFloat())
        val rightVec = com.pdfreader.feature.spatial.math.Vec3(cos(yawRad).toFloat(), 0f, sin(yawRad).toFloat())
        val pos = trackingState.locomotionPosition +
            rightVec * (right * amount) +
            fwd * (forward * amount) +
            com.pdfreader.feature.spatial.math.Vec3.UP * (up * amount)
        trackingState.locomotionPosition = pos
        if (s.trackingStatus.capability == TrackingCapability.ORIENTATION_3DOF) {
            _state.update {
                it.copy(
                    readingProgressText = "3-DoF orientation tracking + software locomotion (simulated position, not physical tracking).",
                )
            }
        }
    }

    fun moveCameraForward(amount: Float) = moveCameraLocomotion(0f, amount, 0f)
    fun moveCameraBackward(amount: Float) = moveCameraLocomotion(0f, -amount, 0f)
    fun strafeCamera(amount: Float) = moveCameraLocomotion(amount, 0f, 0f)
    fun raiseCamera(amount: Float) = moveCameraLocomotion(0f, 0f, amount)

    fun onGamepadMove(x: Float, y: Float) {
        if (_state.value.mode != ReadingMode.VIRTUAL_IMMERSIVE) return
        moveCameraLocomotion(right = x, forward = -y, up = 0f)
    }

    // ------------------------------------------------------------------ mode / prefs

    fun switchMode(mode: ReadingMode) {
        val s = _state.value
        if (s.mode == mode) return
        if (mode == ReadingMode.STANDARD) {
            _state.update { it.copy(toast = "Use Back to return to standard reading.") }
            return
        }
        stopSensors()
        navigator?.setEnabled(false)
        navigator = null
        latestYawDeg = null
        latestYawTimestampNanos = 0L
        workspaceInitialised = false
        trackingState.arPose = null
        trackingState.arTracking = false
        trackingState.capabilityActive = false
        if (mode == ReadingMode.VIRTUAL_IMMERSIVE) {
            renderState.arClearAnchor = true
            workspacePose = com.pdfreader.feature.spatial.math.Pose()
            renderState.mode = mode
            _state.update {
                it.copy(
                    mode = mode,
                    placementMode = false,
                    placementPagePlaced = true,
                    pageOverrides = emptyMap(),
                    trackingStatus = TrackingStatus(),
                    rotational = it.rotational.copy(enabled = false, calibrated = false, residualYawDeg = 0f, relativeYawDeg = 0f),
                    toast = "Virtual immersive reading — camera not used.",
                )
            }
            renderState.movePageMode = _state.value.movePageMode
            applyWorkspaceToRender()
            updateSpatialPrefs { it.copy(readingMode = mode) }
            if (_state.value.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360) ensureNavigator()
            rebuildScene()
            scheduleWindowRender()
        } else {
            renderState.arClearAnchor = true
            renderState.mode = mode
            renderState.placementMode = true
            _state.update {
                it.copy(
                    mode = mode,
                    placementMode = true,
                    placementPagePlaced = false,
                    pageOverrides = emptyMap(),
                    trackingStatus = TrackingStatus(),
                    rotational = it.rotational.copy(enabled = false, calibrated = false, residualYawDeg = 0f, relativeYawDeg = 0f),
                    toast = "AR reading — tap a detected surface to anchor the page.",
                )
            }
            updateSpatialPrefs { it.copy(readingMode = mode) }
            if (_state.value.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360) ensureNavigator()
            refreshArAvailability()
            rebuildScene()
            scheduleWindowRender()
        }
    }

    fun updateSpatialPrefs(transform: (SpatialPreferences) -> SpatialPreferences) {
        val current = _state.value.prefs
        val next = transform(current).sanitized()
        if (next == current) return
        _state.update { it.copy(prefs = next) }
        viewModelScope.launch { runCatching { preferences.setSpatialPreferences(next) } }
        applyPrefsToScene(next)
        rebuildScene()
    }

    fun setLayoutMode(mode: SpatialLayoutMode) {
        _state.update { it.copy(layoutMode = mode) }
        updateSpatialPrefs { it.copy(layoutMode = mode) }
        rebuildScene()
        scheduleWindowRender()
    }

    fun setArrangement(arrangement: SpatialArrangement) {
        _state.update { it.copy(arrangement = arrangement) }
        updateSpatialPrefs { it.copy(arrangement = arrangement) }
        rebuildScene()
        scheduleWindowRender()
    }

    fun setPosture(posture: PagePosture) {
        _state.update { it.copy(posture = posture) }
        updateSpatialPrefs { it.copy(pagePosture = posture) }
        rebuildScene()
    }

    fun setPageOrientation(orientation: PageOrientation) {
        _state.update { it.copy(pageOrientation = orientation) }
        updateSpatialPrefs { it.copy(pageOrientation = orientation) }
        rebuildScene()
    }

    fun setBackground(background: SpatialBackground) {
        updateSpatialPrefs { it.copy(background = background) }
        renderState.background = background
    }

    fun setNavigationMode(mode: SpatialNavigationMode) {
        updateSpatialPrefs { it.copy(navigationMode = mode) }
        if (mode == SpatialNavigationMode.ROTATIONAL_360) {
            navigator = null
            ensureNavigator()
            val yaw = latestYawDeg
            if (yaw != null) {
                if (_state.value.mode == ReadingMode.VIRTUAL_IMMERSIVE) {
                    workspacePose = com.pdfreader.feature.spatial.math.Pose(
                        position = workspacePose.position,
                        orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(yaw, 0f, 0f),
                    )
                    applyWorkspaceToRender()
                }
                _state.update { it.copy(toast = "Rotational navigation 360° enabled and calibrated to the current heading.") }
            } else {
                pendingCalibration = true
                _state.update { it.copy(toast = "Rotational navigation 360° enabled — waiting for orientation sensor.") }
            }
            rebuildScene()
            scheduleWindowRender()
        } else {
            navigator?.setEnabled(false)
            navigator = null
            _state.update {
                it.copy(
                    rotational = it.rotational.copy(enabled = false, calibrated = false, residualYawDeg = 0f, relativeYawDeg = 0f),
                    toast = "Navigation mode: ${mode.label}",
                )
            }
            rebuildScene()
            scheduleWindowRender()
        }
    }

    fun calibrateRotation() {
        val yaw = latestYawDeg
        val s = _state.value
        if (yaw == null) {
            pendingCalibration = true
            _state.update { it.copy(toast = "Move the device so the orientation sensor can calibrate.") }
            return
        }
        navigator?.let { nav ->
            nav.calibrate(yaw, latestYawTimestampNanos)
            _state.update {
                it.copy(
                    rotational = it.rotational.copy(
                        enabled = true,
                        calibrated = true,
                        residualYawDeg = 0f,
                        relativeYawDeg = 0f,
                    ),
                )
            }
        }
        if (s.mode == ReadingMode.VIRTUAL_IMMERSIVE) {
            workspacePose = com.pdfreader.feature.spatial.math.Pose(
                position = workspacePose.position,
                orientation = com.pdfreader.feature.spatial.math.Quat.fromYawPitchRoll(yaw, 0f, 0f),
            )
            workspaceInitialised = true
            applyWorkspaceToRender()
            rebuildScene()
        }
        _state.update { it.copy(toast = "Heading calibrated. Current page unchanged.") }
    }

    fun setDegreesPerPage(degrees: Float) {
        updateSpatialPrefs { it.copy(degreesPerPage = degrees) }
        _state.update { it.copy(rotational = it.rotational.copy(degreesPerPage = degrees.coerceIn(10f, 180f))) }
        navigator?.updateConfig(rotationalConfig(_state.value.prefs))
    }

    fun setRotationSensitivity(sensitivity: Float) {
        updateSpatialPrefs { it.copy(rotationSensitivity = sensitivity) }
        navigator?.updateConfig(rotationalConfig(_state.value.prefs))
    }

    fun setRotationSensitivityAndTransition(sensitivity: Float, transitionMs: Int) {
        updateSpatialPrefs { it.copy(rotationSensitivity = sensitivity, transitionDurationMs = transitionMs) }
        navigator?.updateConfig(rotationalConfig(_state.value.prefs))
    }

    fun setTransitionDuration(ms: Int) {
        updateSpatialPrefs { it.copy(transitionDurationMs = ms) }
        navigator?.updateConfig(rotationalConfig(_state.value.prefs))
        _state.update { it.copy(rotational = it.rotational.copy(transitionDurationMs = ms.coerceIn(0, 1000))) }
    }

    fun setHapticFeedback(enabled: Boolean) = updateSpatialPrefs { it.copy(hapticFeedback = enabled) }

    fun setNavigationSpeed(speed: Float) = updateSpatialPrefs { it.copy(navigationSpeed = speed) }

    fun setMenuPosition(position: com.pdfreader.core.common.model.SpatialMenuPosition) =
        updateSpatialPrefs { it.copy(menuPosition = position) }

    fun setMenuVisible(visible: Boolean) {
        _state.update { it.copy(menuVisible = visible) }
        updateSpatialPrefs { it.copy(menuVisible = visible) }
    }

    fun setContextualControls(enabled: Boolean) = updateSpatialPrefs { it.copy(contextualControls = enabled) }

    fun setDefaultDistance(distance: Float) = updateSpatialPrefs { it.copy(defaultDistanceMeters = distance) }

    fun setDefaultHeight(height: Float) = updateSpatialPrefs { it.copy(defaultHeightMeters = height) }

    fun setPageScale(scale: Float) = updateSpatialPrefs { it.copy(pageScale = scale) }

    fun setTrackingMode(mode: PhysicalTrackingMode) {
        updateSpatialPrefs { it.copy(trackingMode = mode) }
        val note = when {
            _state.value.mode == ReadingMode.VIRTUAL_IMMERSIVE && mode == PhysicalTrackingMode.SIX_DOF ->
                "Virtual mode has no camera-less 6-DoF positional hardware; using 3-DoF orientation plus software locomotion."
            mode == PhysicalTrackingMode.ORIENTATION_ONLY -> "Orientation-only tracking selected where supported."
            else -> null
        }
        if (note != null) _state.update { it.copy(toast = note) }
    }

    // ------------------------------------------------------------------ AR availability

    fun refreshArAvailability() {
        viewModelScope.launch(Dispatchers.IO) {
            val availability = arSessionManager.availability(appContext)
            _state.update { it.copy(arAvailability = availability) }
        }
    }

    fun requestArInstall(activity: android.app.Activity) {
        val installed = arSessionManager.requestInstall(activity)
        _state.update {
            it.copy(
                toast = if (installed) "ARCore is installed." else (arSessionManager.lastError ?: "ARCore is not installed."),
            )
        }
        refreshArAvailability()
    }

    // ------------------------------------------------------------------ input / picking

    fun onTapNdc(ndcX: Float, ndcY: Float) {
        val s = _state.value
        if (s.loading || s.pageCount <= 0) return
        if (s.mode == ReadingMode.AR && (s.placementMode || !s.placementPagePlaced)) {
            val w = trackingState.viewportWidth.coerceAtLeast(1)
            val h = trackingState.viewportHeight.coerceAtLeast(1)
            val px = ((ndcX + 1f) * 0.5f * w).coerceIn(0f, (w - 1).toFloat())
            val py = ((1f - ndcY) * 0.5f * h).coerceIn(0f, (h - 1).toFloat())
            renderState.pendingHitTest = PendingHitTest(px, py)
            return
        }
        if (!s.placementPagePlaced && s.mode == ReadingMode.AR) return
        val camera = cameraPose()
        val ray = SpatialPicker.screenRay(ndcX, ndcY, camera, trackingState.tanHalfFovX, trackingState.tanHalfFovY)
        val transforms = renderState.pages.filter { !it.previewInFront }.map { rp ->
            SpatialLayoutEngine.resolveWorld(
                placement = rp.placement,
                workspace = renderState.effectiveWorkspacePose,
                override = rp.override,
                posture = s.posture,
                cameraPose = camera,
            )
        }
        val hit = SpatialPicker.pick(transforms, ray)
        if (hit == null) {
            _state.update { it.copy(selectedBlock = null, selectedBlockPage = null) }
            rebuildOverlays()
            return
        }
        if (hit.pageIndex != currentPage) {
            goToPage(hit.pageIndex, wrap = false, syncNavigator = true)
        }
        val page = hit.pageIndex
        val u = hit.u
        val v = hit.v
        viewModelScope.launch {
            var blocks = _state.value.pageBlocks[page]
            if (blocks == null) {
                blocks = runCatching { textProvider.ensurePageText(documentId, page, Priority.P1, allowOcr = false) }
                    .getOrElse { emptyList() }
                _state.update { it.copy(pageBlocks = it.pageBlocks + (page to blocks)) }
            }
            val selected = blocks
                .filter { it.text.isNotBlank() && it.bounds.contains(u, v) }
                .minByOrNull { it.bounds.width * it.bounds.height }
            _state.update { it.copy(selectedBlock = selected, selectedBlockPage = if (selected != null) page else null) }
            rebuildOverlays()
        }
    }

    // ------------------------------------------------------------------ text / annotations / bookmarks

    fun selectBlock(block: TextBlock, page: Int) {
        _state.update { it.copy(selectedBlock = block, selectedBlockPage = page) }
        rebuildOverlays()
    }

    fun clearSelection() {
        _state.update { it.copy(selectedBlock = null, selectedBlockPage = null) }
        rebuildOverlays()
    }

    private fun sectionForPage(page: Int): String? =
        _state.value.sections.lastOrNull { page in it.startPage..it.endPage }?.id

    fun addHighlight(page: Int, rects: List<PageRect>, color: HighlightColor, text: String? = null, blockId: String? = null) {
        if (rects.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val annotation = Annotation(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                type = AnnotationType.HIGHLIGHT,
                color = color,
                rects = rects.map { it.clamp01() },
                text = text,
                sectionId = sectionForPage(page),
                blockId = blockId,
                createdAt = now,
                updatedAt = now,
            )
            runCatching { annotationRepository.upsert(annotation) }
                .onSuccess {
                    _state.update { it.copy(toast = "Highlight added", selectedBlock = null, selectedBlockPage = null) }
                }
                .onFailure { _state.update { it.copy(toast = "Could not save highlight") } }
        }
    }

    fun addNote(page: Int, rect: PageRect, note: String, blockId: String? = null, text: String? = null) {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val annotation = Annotation(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                type = AnnotationType.NOTE,
                color = null,
                rects = listOf(rect.clamp01()),
                text = text,
                note = trimmed,
                sectionId = sectionForPage(page),
                blockId = blockId,
                createdAt = now,
                updatedAt = now,
            )
            runCatching { annotationRepository.upsert(annotation) }
                .onSuccess {
                    _state.update { it.copy(toast = "Note added", selectedBlock = null, selectedBlockPage = null) }
                }
                .onFailure { _state.update { it.copy(toast = "Could not save note") } }
        }
    }

    fun deleteAnnotation(id: String) {
        viewModelScope.launch { runCatching { annotationRepository.delete(id) } }
    }

    fun addPageBookmark() {
        val page = _state.value.currentPage
        viewModelScope.launch {
            val bookmark = Bookmark(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                sectionId = sectionForPage(page),
                kind = BookmarkKind.PAGE,
                label = "Page ${page + 1}",
                createdAt = System.currentTimeMillis(),
            )
            runCatching { bookmarkRepository.upsert(bookmark) }
                .onSuccess { _state.update { it.copy(toast = "Bookmark added on page ${page + 1}") } }
        }
    }

    fun addPassageBookmark(block: TextBlock, page: Int) {
        viewModelScope.launch {
            val bookmark = Bookmark(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                pageIndex = page,
                sectionId = block.sectionId ?: sectionForPage(page),
                blockId = block.id,
                textOffset = 0,
                kind = BookmarkKind.PASSAGE,
                label = block.text.take(60),
                snippet = block.text.take(180),
                createdAt = System.currentTimeMillis(),
            )
            runCatching { bookmarkRepository.upsert(bookmark) }
                .onSuccess {
                    _state.update { it.copy(toast = "Passage bookmarked", selectedBlock = null, selectedBlockPage = null) }
                }
        }
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch { runCatching { bookmarkRepository.delete(id) } }
    }

    fun copySelectedText() {
        val block = _state.value.selectedBlock ?: return
        clipboard?.setPrimaryClip(ClipData.newPlainText("PDF text", block.text))
        _state.update { it.copy(toast = "Selected text copied.") }
    }

    fun runOcrCurrentPage() {
        val page = currentPage
        viewModelScope.launch {
            _state.update { it.copy(toast = "Extracting text / running OCR for page ${page + 1}…") }
            val blocks = runCatching {
                textProvider.ensurePageText(documentId, page, Priority.P2, allowOcr = true)
            }.getOrElse { emptyList() }
            _state.update {
                it.copy(
                    pageBlocks = it.pageBlocks + (page to blocks),
                    toast = if (blocks.isEmpty()) "No text was recognised on this page." else "Page ${page + 1}: ${blocks.size} text block(s) ready.",
                )
            }
            rebuildOverlays()
        }
    }

    // ------------------------------------------------------------------ search

    fun onSearchQueryChange(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun submitSearch(query: String = _state.value.searchQuery) {
        val q = query.trim()
        if (q.isEmpty()) {
            _state.update { it.copy(searchResults = emptyList(), searchRunning = false) }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(searchRunning = true) }
            val results = runCatching { searchRepository.search(SearchRequest(q, documentId = documentId, limit = 100)) }
                .getOrElse { emptyList() }
            _state.update { it.copy(searchResults = results, searchRunning = false) }
            runCatching { searchRepository.addHistory(q) }
            results.firstOrNull()?.let { openSearchHit(it) }
        }
    }

    fun openSearchHit(hit: SearchHit) {
        _state.update { it.copy(highlightedBlocks = setOf(hit.blockId), selectedBlock = null, selectedBlockPage = null) }
        ensurePageBlocks(hit.pageIndex, allowOcr = false, priority = Priority.P1, force = true)
        goToPage(hit.pageIndex, wrap = false, syncNavigator = true)
        rebuildOverlays()
    }

    fun clearSearchHighlights() {
        _state.update { it.copy(highlightedBlocks = emptySet()) }
        rebuildOverlays()
    }

    // ------------------------------------------------------------------ TTS

    fun readFromBlock(block: TextBlock, page: Int) {
        _state.update { it.copy(selectedBlock = null, selectedBlockPage = null) }
        tts.playFromBlock(documentId, page, block.id)
    }

    fun ttsSeekToCurrentPage() = tts.seekToPage(documentId, currentPage)
    fun ttsTogglePlayPause() = tts.togglePlayPause()
    fun ttsPause() = tts.pause()
    fun ttsResume() = tts.resume()
    fun ttsStop() = tts.stop()
    fun ttsNextChunk() = tts.nextChunk()
    fun ttsPreviousChunk() = tts.previousChunk()
    fun ttsSetSpeed(speed: Float) {
        tts.setSpeed(speed)
        viewModelScope.launch { runCatching { preferences.setTtsSpeed(speed) } }
    }

    fun refreshVoices() {
        viewModelScope.launch {
            val voices = runCatching { voiceCatalog.refresh() }.getOrElse { emptyList() }
            _state.update { it.copy(voices = voices) }
        }
    }

    fun setPreferredVoice(language: com.pdfreader.core.common.model.SpeechLanguage, voiceName: String?) {
        viewModelScope.launch {
            runCatching { preferences.setPreferredVoice(language, voiceName) }
            _state.update { it.copy(toast = if (voiceName != null) "Voice selected: $voiceName" else "Automatic voice selection restored.") }
        }
    }

    fun setPreferredGender(language: com.pdfreader.core.common.model.SpeechLanguage, gender: VoiceGender) {
        viewModelScope.launch { runCatching { preferences.setPreferredGender(language, gender) } }
    }

    fun createGlView(context: Context): com.pdfreader.feature.spatial.render.SpatialGlView =
        com.pdfreader.feature.spatial.render.SpatialGlView(
            context = context,
            renderState = renderState,
            trackingState = trackingState,
            cache = pageCache,
            arSessionManager = arSessionManager,
            renderListener = renderListener,
            inputListener = inputListener,
        )

    fun ensureArSession(): com.pdfreader.feature.spatial.ar.ArSessionResult =
        arSessionManager.ensureSession(appContext)

    fun resumeArSession(): com.pdfreader.feature.spatial.ar.ArSessionResult = arSessionManager.resume()
    fun pauseArSession() = arSessionManager.pause()
    fun closeArSession() = arSessionManager.close()

    fun setFollowPlayback(enabled: Boolean) {
        _state.update { it.copy(followPlayback = enabled) }
        viewModelScope.launch { runCatching { preferences.setFollowPlayback(enabled) } }
    }

    suspend fun loadThumbnail(page: Int, aspect: Float): android.graphics.Bitmap? {
        val h = handle ?: return null
        return tileController.loadPagePreview(h, page, aspect, 220)
    }

    fun currentPageInfoAspect(page: Int): Float = _state.value.pageAspects[page] ?: 1.414f

    // ------------------------------------------------------------------ misc / persistence

    fun toast(message: String) {
        _state.update { it.copy(toast = message) }
    }

    fun dismissToast() {
        _state.update { it.copy(toast = null) }
    }

    fun saveProgressNow() {
        progressUpdates.trySend(currentPage)
    }

    private suspend fun persistProgress(page: Int) {
        runCatching {
            readingProgressRepository.saveProgress(
                ReadingProgress(
                    documentId = documentId,
                    pageIndex = page,
                    pageProgress = 0f,
                    blockId = _state.value.pageBlocks[page]?.firstOrNull()?.id,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun onLeaving() {
        renderJob?.cancel()
        prefetchJob?.cancel()
        searchJob?.cancel()
        saveProgressNow()
        stopSensors()
        coordinator.setActivity(if (tts.snapshot.value.isActive) UserActivity.TTS_PLAYBACK else UserActivity.IDLE)
    }

    override fun onCleared() {
        saveProgressNow()
        progressUpdates.close()
        stopSensors()
        handle?.let { h -> releaseScope.launch { runCatching { sessionManager.release(h) } } }
        handle = null
        coordinator.setActivity(if (tts.snapshot.value.isActive) UserActivity.TTS_PLAYBACK else UserActivity.IDLE)
        super.onCleared()
    }

    companion object {
        const val CURRENT_TEXTURE_WIDTH = 1024
        const val ADJACENT_TEXTURE_WIDTH = 512
    }
}
