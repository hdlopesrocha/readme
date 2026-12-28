package com.pdfreader.feature.spatial

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.AnnotationType
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.HighlightColor
import com.pdfreader.core.common.model.PageOrientation
import com.pdfreader.core.common.model.PagePosture
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.PhysicalTrackingMode
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.SpatialArrangement
import com.pdfreader.core.common.model.SpatialBackground
import com.pdfreader.core.common.model.SpatialLayoutMode
import com.pdfreader.core.common.model.SpatialMenuPosition
import com.pdfreader.core.common.model.SpatialNavigationMode
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsVoiceInfo
import com.pdfreader.core.common.port.TtsHighlight
import com.pdfreader.core.common.port.TtsPlayerSnapshot
import com.pdfreader.core.common.port.TtsPortStatus
import com.pdfreader.core.designsystem.EmptyState
import com.pdfreader.feature.spatial.ar.ArAvailability
import com.pdfreader.feature.spatial.render.SpatialGlView
import com.pdfreader.feature.spatial.tracking.TrackingCapability
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun SpatialRoute(
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: SpatialViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tts by viewModel.ttsSnapshot.collectAsStateWithLifecycle()
    val highlight by viewModel.ttsHighlight.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentMode by rememberUpdatedState(state.mode)

    DisposableEffect(viewModel, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onHostPause()
                Lifecycle.Event.ON_RESUME -> viewModel.onHostResume(currentMode)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onLeaving()
        }
    }
    SpatialScreen(
        state = state,
        tts = tts,
        highlight = highlight,
        viewModel = viewModel,
        onBack = onBack,
        onOpenPlayer = onOpenPlayer,
        onOpenSettings = onOpenSettings,
    )
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpatialScreen(
    state: SpatialUiState,
    tts: TtsPlayerSnapshot,
    highlight: TtsHighlight?,
    viewModel: SpatialViewModel,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    var glView by remember { mutableStateOf<SpatialGlView?>(null) }
    var arSessionReady by remember { mutableStateOf(false) }
    var arSessionError by remember { mutableStateOf<String?>(null) }
    var cameraGranted by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (!granted) viewModel.toast("Camera permission is required for AR. Virtual reading does not use the camera.")
    }

    var showToc by remember { mutableStateOf(false) }
    var showThumbs by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showAnnotations by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showGoTo by remember { mutableStateOf(false) }
    var showVoicePicker by remember { mutableStateOf(false) }
    var noteTarget by remember { mutableStateOf<Triple<Int, PageRect, TextBlock?>?>(null) }

    LaunchedEffect(state.toast) {
        state.toast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissToast()
        }
    }

    LaunchedEffect(state.hapticTrigger) {
        if (state.hapticTrigger > 0 && state.prefs.hapticFeedback) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    // ---- AR availability / permission (only in AR mode; virtual never touches the camera)
    LaunchedEffect(state.mode) {
        if (state.mode == ReadingMode.AR) {
            viewModel.refreshArAvailability()
            if (!cameraGranted && !permissionRequested) {
                permissionRequested = true
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        } else {
            arSessionReady = false
            arSessionError = null
            viewModel.closeArSession()
            viewModel.startSensors()
        }
    }

    LaunchedEffect(state.mode, cameraGranted, state.arAvailability) {
        if (state.mode == ReadingMode.AR && cameraGranted && state.arAvailability == ArAvailability.SUPPORTED) {
            val result = viewModel.ensureArSession()
            if (result.ok) {
                arSessionError = null
                arSessionReady = true
            } else {
                arSessionError = result.message ?: "ARCore could not start."
                arSessionReady = false
            }
        }
    }

    // ---- GL surface + ARCore session lifecycle
    val currentModeState by rememberUpdatedState(state.mode)
    val currentArReady by rememberUpdatedState(arSessionReady)
    val currentGlView by rememberUpdatedState(glView)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (currentModeState == ReadingMode.AR && currentArReady) {
                        val r = viewModel.resumeArSession()
                        if (!r.ok) {
                            arSessionError = r.message
                            viewModel.toast(r.message ?: "AR session could not resume.")
                        }
                    }
                    currentGlView?.onResume()
                    viewModel.onHostResume(currentModeState)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.onHostPause()
                    if (currentModeState == ReadingMode.AR) viewModel.pauseArSession()
                    currentGlView?.onPause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // When a new GL view is attached (mode switch or AR ready), resume it if the host is resumed.
    LaunchedEffect(glView, state.mode, arSessionReady) {
        val v = glView
        if (v != null && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            if (state.mode == ReadingMode.AR && arSessionReady) {
                val r = viewModel.resumeArSession()
                if (!r.ok) {
                    arSessionError = r.message
                }
            }
            v.onResume()
            v.requestFocus()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.pauseArSession()
            viewModel.closeArSession()
            glView?.releaseRenderer()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            state.error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Filled.Close,
                        title = "Cannot open document",
                        message = state.error,
                        actionLabel = "Go back",
                        onAction = onBack,
                    )
                }
                return@Box
            }
            state.loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(8.dp))
                        Text("Preparing spatial reading…", color = Color.White)
                    }
                }
                return@Box
            }
        }

        val arBlocked = state.mode == ReadingMode.AR && (
            !cameraGranted ||
                state.arAvailability != ArAvailability.SUPPORTED ||
                !arSessionReady
            )

        if (!arBlocked) {
            key(state.mode, arSessionReady) {
                AndroidView(
                    factory = { ctx ->
                        viewModel.createGlView(ctx).also { glView = it }
                    },
                    modifier = Modifier.fillMaxSize().testTag("spatial_surface"),
                    update = { glView = it },
                )
            }
        } else {
            // AR fallback panel (camera permission / ARCore installation / unsupported device).
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    tonalElevation = 6.dp,
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Augmented Reality", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        val message = when {
                            state.mode != ReadingMode.AR -> ""
                            !cameraGranted -> "Camera permission is required to display the real camera background and run ARCore world tracking. Permission is never requested in standard or virtual reading."
                            state.arAvailability == ArAvailability.UNSUPPORTED -> "This device does not support ARCore. Virtual immersive reading works without the camera."
                            state.arAvailability == ArAvailability.NEEDS_INSTALL -> "ARCore is not installed on this device. Install ARCore to use augmented reality, or continue with camera-less virtual reading."
                            state.arAvailability == ArAvailability.UNKNOWN -> "Checking ARCore availability…"
                            else -> arSessionError ?: "ARCore is starting…"
                        }
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!cameraGranted) {
                                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Grant camera permission") }
                            }
                            if (state.arAvailability == ArAvailability.NEEDS_INSTALL && activity != null) {
                                Button(onClick = { viewModel.requestArInstall(activity) }) { Text("Install ARCore") }
                            }
                            if (state.arAvailability == ArAvailability.UNKNOWN) {
                                OutlinedButton(onClick = { viewModel.refreshArAvailability() }) { Text("Check again") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.switchMode(ReadingMode.VIRTUAL_IMMERSIVE) }) { Text("Use virtual immersive") }
                            OutlinedButton(onClick = onBack) { Text("Standard reading") }
                        }
                    }
                }
            }
        }

        // ---- top bar
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(8.dp)) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to standard reading") }
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.document?.title ?: state.document?.displayName ?: "Document",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "Page ${state.currentPage + 1} of ${state.pageCount} · ${state.mode.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Spatial settings") }
                    IconButton(onClick = { viewModel.setMenuVisible(!state.menuVisible) }) {
                        Icon(Icons.Filled.Menu, contentDescription = if (state.menuVisible) "Hide spatial menu" else "Show spatial menu")
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                TrackingChip(state)
            }
            if (state.mode == ReadingMode.AR && (!state.placementPagePlaced || state.placementMode)) {
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        if (state.placementMode) "Tap a detected floor or wall to anchor the page" else "Placement mode off",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (state.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360) {
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        "ROTATIONAL NAVIGATION — 360° · ${state.prefs.degreesPerPage.toInt()}°/page · " +
                            (if (state.rotational.calibrated) "calibrated" else "calibrating…"),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (state.prefs.contextualControls) {
                val selected = state.selectedBlock
                val selectedPage = state.selectedBlockPage
                if (selected != null && selectedPage != null) {
                    Spacer(Modifier.height(6.dp))
                    SpatialBlockActionBar(
                        block = selected,
                        onRead = { viewModel.readFromBlock(selected, selectedPage) },
                        onHighlight = { color ->
                            viewModel.addHighlight(selectedPage, listOf(selected.bounds), color, selected.text, selected.id)
                        },
                        onNote = { noteTarget = Triple(selectedPage, selected.bounds, selected) },
                        onBookmark = { viewModel.addPassageBookmark(selected, selectedPage) },
                        onCopy = viewModel::copySelectedText,
                        onDismiss = viewModel::clearSelection,
                    )
                }
            }
            val ttsForDoc = tts.documentId != null && tts.documentId == state.document?.id
            val showTtsBar = ttsForDoc && (tts.isActive || tts.status == TtsPortStatus.ERROR)
            if (showTtsBar) {
                Spacer(Modifier.height(6.dp))
                SpatialTtsBar(
                    tts = tts,
                    highlight = highlight,
                    onToggle = viewModel::ttsTogglePlayPause,
                    onStop = viewModel::ttsStop,
                    onPrevious = viewModel::ttsPreviousChunk,
                    onNext = viewModel::ttsNextChunk,
                    onPlayPage = viewModel::ttsSeekToCurrentPage,
                    onOpenPlayer = onOpenPlayer,
                )
            }
        }

        if (state.prefs.menuVisible) {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 88.dp, bottom = 96.dp)) {
                SpatialMenuPanel(
                    state = state,
                    viewModel = viewModel,
                    tts = tts,
                    onOpenToc = { showToc = true },
                    onOpenSearch = { showSearch = true },
                    onOpenThumbs = { showThumbs = true },
                    onOpenAnnotations = { showAnnotations = true },
                    onOpenBookmarks = { showBookmarks = true },
                    onOpenGoTo = { showGoTo = true },
                    onOpenVoicePicker = { viewModel.refreshVoices(); showVoicePicker = true },
                    onOpenSettings = onOpenSettings,
                    onBackToStandard = onBack,
                )
            }
        }

        // ---- snackbar
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 90.dp), contentAlignment = Alignment.BottomCenter) {
            SnackbarHost(snackbarHostState)
        }
    }

    if (showSearch) {
        SpatialSearchSheet(
            state = state,
            onQueryChange = viewModel::onSearchQueryChange,
            onSubmit = { viewModel.submitSearch() },
            onOpenHit = { viewModel.openSearchHit(it); showSearch = false },
            onClearHighlights = viewModel::clearSearchHighlights,
            onDismiss = { showSearch = false },
        )
    }
    if (showToc) {
        SpatialTocSheet(
            state = state,
            onJump = { viewModel.jumpToPage(it); showToc = false },
            onBuild = viewModel::buildStructureNow,
            onDismiss = { showToc = false },
        )
    }
    if (showThumbs) {
        SpatialThumbnailsSheet(
            state = state,
            loadThumbnail = { page, aspect -> viewModel.loadThumbnail(page, aspect) },
            onJump = { viewModel.jumpToPage(it); showThumbs = false },
            onDismiss = { showThumbs = false },
        )
    }
    if (showAnnotations) {
        SpatialAnnotationsSheet(
            state = state,
            onJump = { viewModel.jumpToPage(it); showAnnotations = false },
            onDeleteAnnotation = viewModel::deleteAnnotation,
            onDeleteBookmark = viewModel::deleteBookmark,
            onDismiss = { showAnnotations = false },
        )
    }
    if (showBookmarks) {
        SpatialBookmarksSheet(
            state = state,
            onJump = { viewModel.jumpToPage(it); showBookmarks = false },
            onAddPage = viewModel::addPageBookmark,
            onDelete = viewModel::deleteBookmark,
            onDismiss = { showBookmarks = false },
        )
    }
    if (showVoicePicker) {
        VoicePickerDialog(
            voices = state.voices,
            currentVoice = tts.voiceName,
            onSelect = { language, name -> viewModel.setPreferredVoice(language, name) },
            onDismiss = { showVoicePicker = false },
        )
    }
    noteTarget?.let { (page, rect, block) ->
        NoteDialog(
            onDismiss = { noteTarget = null },
            onConfirm = { text ->
                viewModel.addNote(page, rect, text, block?.id, block?.text)
                noteTarget = null
            },
        )
    }
    if (showGoTo) {
        GoToPageDialog(
            pageCount = state.pageCount,
            onDismiss = { showGoTo = false },
            onGo = { page -> viewModel.jumpToPage(page - 1); showGoTo = false },
        )
    }
}

@Composable
private fun TrackingChip(state: SpatialUiState) {
    val status = state.trackingStatus
    val text = when (state.mode) {
        ReadingMode.AR -> when {
            status.active && status.capability == TrackingCapability.AR_WORLD_6DOF ->
                "ARCore 6-DoF world tracking · active"
            status.active -> status.message ?: "ARCore tracking"
            else -> status.message ?: "ARCore · initialising"
        }
        else -> when (status.capability) {
            TrackingCapability.ORIENTATION_3DOF -> if (status.active) "3-DoF orientation tracking · position fixed" else "Orientation sensor starting…"
            TrackingCapability.NONE -> status.message ?: "No orientation sensor"
            else -> status.message ?: status.capability.label
        }
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SpatialBlockActionBar(
    block: TextBlock,
    onRead: () -> Unit,
    onHighlight: (HighlightColor) -> Unit,
    onNote: () -> Unit,
    onBookmark: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), tonalElevation = 8.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(block.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close selection") }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextButton(onClick = onRead) { Text("Read from here") }
                HighlightColor.entries.forEach { color ->
                    val c = when (color) {
                        HighlightColor.YELLOW -> Color(0xFFFFD54F)
                        HighlightColor.GREEN -> Color(0xFF66BB6A)
                        HighlightColor.BLUE -> Color(0xFF42A5F5)
                        HighlightColor.RED -> Color(0xFFEF5350)
                    }
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape)
                            .clickable { onHighlight(color) },
                    )
                }
                TextButton(onClick = onNote) { Text("Note") }
                TextButton(onClick = onBookmark) { Text("Bookmark") }
                TextButton(onClick = onCopy) { Text("Copy") }
            }
        }
    }
}

@Composable
private fun SpatialTtsBar(
    tts: TtsPlayerSnapshot,
    highlight: TtsHighlight?,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPlayPage: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f), tonalElevation = 8.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            val ttsError = tts.errorMessage
            if (tts.status == TtsPortStatus.ERROR && ttsError != null) {
                Text(ttsError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                Text(
                    tts.chunkText ?: if (tts.status == TtsPortStatus.PREPARING) "Preparing speech…" else "",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (highlight?.precise == true) FontWeight.Medium else FontWeight.Normal,
                )
            }
            val fraction = if (tts.durationMs > 0) (tts.positionMs.toFloat() / tts.durationMs).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onPlayPage, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                    Text("Read page", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onPrevious, modifier = Modifier.size(34.dp)) { Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous chunk") }
                IconButton(onClick = onToggle, modifier = Modifier.size(34.dp)) {
                    Icon(
                        if (tts.status == TtsPortStatus.PLAYING || tts.status == TtsPortStatus.PREPARING) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = "Play or pause",
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) { Icon(Icons.Filled.SkipNext, contentDescription = "Next chunk") }
                IconButton(onClick = onStop, modifier = Modifier.size(34.dp)) { Icon(Icons.Filled.Stop, contentDescription = "Stop") }
                IconButton(onClick = onOpenPlayer, modifier = Modifier.size(34.dp)) { Icon(Icons.Filled.VolumeUp, contentDescription = "Open audio player") }
            }
        }
    }
}

@Composable
private fun SpatialMenuPanel(
    state: SpatialUiState,
    viewModel: SpatialViewModel,
    tts: TtsPlayerSnapshot,
    onOpenToc: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenThumbs: () -> Unit,
    onOpenAnnotations: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenGoTo: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onOpenSettings: () -> Unit,
    onBackToStandard: () -> Unit,
) {
    val pos = state.prefs.menuPosition
    val alignment = when (pos) {
        SpatialMenuPosition.START -> Alignment.CenterStart
        SpatialMenuPosition.END -> Alignment.CenterEnd
        SpatialMenuPosition.TOP -> Alignment.TopCenter
        SpatialMenuPosition.BOTTOM -> Alignment.BottomCenter
    }
    val sizeModifier = when (pos) {
        SpatialMenuPosition.START, SpatialMenuPosition.END -> Modifier.widthIn(max = 340.dp).fillMaxHeight(0.94f)
        else -> Modifier.fillMaxWidth().heightIn(max = 360.dp)
    }
    Box(Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.align(alignment).then(sizeModifier).testTag("spatial_menu"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 8.dp,
        ) {
            Column(Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Spatial menu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.setMenuVisible(false) }) { Text("Hide") }
                }
                HorizontalDivider()
                LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // ---------------- Reading
                    item { MenuSection("Reading") }
                    item {
                        MenuCard {
                            Text("Page ${state.currentPage + 1} / ${state.pageCount}", style = MaterialTheme.typography.bodyMedium)
                            MenuButtonRow {
                                OutlinedButton(onClick = viewModel::previousPage) { Text("Previous") }
                                OutlinedButton(onClick = viewModel::nextPage) { Text("Next") }
                                OutlinedButton(onClick = onOpenGoTo) { Text("Go to page") }
                            }
                            MenuChipRow(
                                options = SpatialLayoutMode.entries.map { it to it.label },
                                selected = state.layoutMode,
                                onSelect = viewModel::setLayoutMode,
                            )
                            MenuButtonRow {
                                OutlinedButton(onClick = onOpenThumbs) { Text("Thumbnails") }
                                OutlinedButton(onClick = onOpenToc) { Text("Table of contents") }
                            }
                        }
                    }

                    // ---------------- Spatial controls
                    item { MenuSection("Spatial controls") }
                    item {
                        MenuCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Move page mode", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Switch(checked = state.movePageMode, onCheckedChange = { viewModel.toggleMovePageMode() })
                            }
                            MenuButtonRow {
                                SmallButton("←") { viewModel.movePage(right = -0.05f) }
                                SmallButton("→") { viewModel.movePage(right = 0.05f) }
                                SmallButton("↑") { viewModel.adjustPageHeight(0.05f) }
                                SmallButton("↓") { viewModel.adjustPageHeight(-0.05f) }
                                SmallButton("Closer") { viewModel.adjustPageDistance(-0.08f) }
                                SmallButton("Farther") { viewModel.adjustPageDistance(0.08f) }
                            }
                            MenuButtonRow {
                                SmallButton("Yaw −15") { viewModel.rotatePage(yaw = -15f) }
                                SmallButton("Yaw +15") { viewModel.rotatePage(yaw = 15f) }
                                SmallButton("Pitch −10") { viewModel.rotatePage(pitch = -10f) }
                                SmallButton("Pitch +10") { viewModel.rotatePage(pitch = 10f) }
                            }
                            MenuButtonRow {
                                SmallButton("Roll −15") { viewModel.rotatePage(roll = -15f) }
                                SmallButton("Roll +15") { viewModel.rotatePage(roll = 15f) }
                                SmallButton("Smaller") { viewModel.resizePage(0.9f) }
                                SmallButton("Larger") { viewModel.resizePage(1.1f) }
                            }
                            MenuButtonRow {
                                SmallButton("Zoom −") { viewModel.zoomBy(0.9f) }
                                SmallButton("Zoom +") { viewModel.zoomBy(1.1f) }
                                SmallButton("Recenter") { viewModel.recenter() }
                                SmallButton("Reset") { viewModel.resetTransforms() }
                            }
                            Text("Zoom ${String.format(Locale.US, "%.2f", state.sceneZoom)}× · distance ${String.format(Locale.US, "%.2f", state.prefs.defaultDistanceMeters)} m · page scale ${String.format(Locale.US, "%.2f", state.prefs.pageScale)}×", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            MenuChipRow(
                                options = PagePosture.entries.map { it to it.label },
                                selected = state.posture,
                                onSelect = viewModel::setPosture,
                            )
                            MenuChipRow(
                                options = PageOrientation.entries.map { it to it.label },
                                selected = state.pageOrientation,
                                onSelect = viewModel::setPageOrientation,
                            )
                            if (state.mode == ReadingMode.AR) {
                                OutlinedButton(onClick = viewModel::togglePlacementMode) {
                                    Text(if (state.placementMode) "Placement mode: on" else "Place page on surface")
                                }
                            }
                        }
                    }

                    // ---------------- Navigation
                    item { MenuSection("Navigation") }
                    item {
                        MenuCard {
                            MenuChipRow(
                                options = SpatialNavigationMode.entries.map { it to it.label },
                                selected = state.prefs.navigationMode,
                                onSelect = viewModel::setNavigationMode,
                            )
                            if (state.prefs.navigationMode == SpatialNavigationMode.ROTATIONAL_360) {
                                MenuButtonRow {
                                    Button(onClick = viewModel::calibrateRotation) { Text("Calibrate heading") }
                                    OutlinedButton(onClick = viewModel::recenter) { Text("Recenter") }
                                }
                                MenuSlider(
                                    label = "Degrees per page: ${state.prefs.degreesPerPage.toInt()}°",
                                    value = state.prefs.degreesPerPage,
                                    range = 10f..180f,
                                    onChange = viewModel::setDegreesPerPage,
                                )
                                MenuSlider(
                                    label = "Rotation sensitivity: ${String.format(Locale.US, "%.2f", state.prefs.rotationSensitivity)}×",
                                    value = state.prefs.rotationSensitivity,
                                    range = 0.25f..2f,
                                    onChange = viewModel::setRotationSensitivity,
                                )
                                MenuSlider(
                                    label = "Transition duration: ${state.prefs.transitionDurationMs} ms",
                                    value = state.prefs.transitionDurationMs.toFloat(),
                                    range = 0f..1000f,
                                    onChange = { viewModel.setTransitionDuration(it.toInt()) },
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Haptic feedback", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    Switch(checked = state.prefs.hapticFeedback, onCheckedChange = viewModel::setHapticFeedback)
                                }
                            }
                            MenuSlider(
                                label = "Movement speed: ${String.format(Locale.US, "%.2f", state.prefs.navigationSpeed)}×",
                                value = state.prefs.navigationSpeed,
                                range = 0.25f..3f,
                                onChange = viewModel::setNavigationSpeed,
                            )
                            if (state.mode == ReadingMode.VIRTUAL_IMMERSIVE) {
                                Text("Directional spatial controls (software locomotion — virtual camera only, not physical tracking)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                MenuButtonRow {
                                    SmallButton("↑ Forward") { viewModel.moveCameraForward(1f) }
                                    SmallButton("↓ Back") { viewModel.moveCameraBackward(1f) }
                                    SmallButton("← Left") { viewModel.strafeCamera(-1f) }
                                    SmallButton("→ Right") { viewModel.strafeCamera(1f) }
                                    SmallButton("Raise") { viewModel.raiseCamera(1f) }
                                    SmallButton("Lower") { viewModel.raiseCamera(-1f) }
                                }
                            } else {
                                Text("Translation uses ARCore physical 6-DoF world tracking. Directional buttons do not simulate physical movement in AR.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                "Discontinuities rejected: ${state.rotational.discontinuityCount} · ${if (state.rotational.enabled) (if (state.rotational.calibrated) "calibrated" else "awaiting calibration") else "rotational nav off"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // ---------------- Document tools
                    item { MenuSection("Document tools") }
                    item {
                        MenuCard {
                            MenuButtonRow {
                                OutlinedButton(onClick = onOpenToc) { Text("TOC") }
                                OutlinedButton(onClick = onOpenSearch) { Text("Search") }
                                OutlinedButton(onClick = onOpenThumbs) { Text("Thumbnails") }
                            }
                            MenuButtonRow {
                                OutlinedButton(onClick = onOpenBookmarks) { Text("Bookmarks") }
                                OutlinedButton(onClick = onOpenAnnotations) { Text("Annotations") }
                            }
                            MenuButtonRow {
                                OutlinedButton(onClick = viewModel::runOcrCurrentPage) { Text("OCR page") }
                                OutlinedButton(onClick = { viewModel.toast("Tap a page to select a text block.") }) { Text("Text selection") }
                                OutlinedButton(onClick = viewModel::copySelectedText) { Text("Copy selection") }
                            }
                        }
                    }

                    // ---------------- Audio
                    item { MenuSection("Audio") }
                    item {
                        MenuCard {
                            val ttsForDoc = tts.documentId == state.document?.id
                            Text(
                                if (ttsForDoc && tts.isActive) "TTS: ${tts.status.name.lowercase()} · ${tts.chunkText?.take(60) ?: ""}" else "Text-to-speech ready",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            MenuButtonRow {
                                Button(onClick = viewModel::ttsSeekToCurrentPage) { Text("Play page") }
                                OutlinedButton(onClick = viewModel::ttsTogglePlayPause) { Text("Play / Pause") }
                                OutlinedButton(onClick = viewModel::ttsStop) { Text("Stop") }
                            }
                            MenuButtonRow {
                                OutlinedButton(onClick = viewModel::ttsPreviousChunk) { Text("Prev chunk") }
                                OutlinedButton(onClick = viewModel::ttsNextChunk) { Text("Next chunk") }
                                OutlinedButton(onClick = onOpenVoicePicker) { Text("Voice selection…") }
                            }
                            val speed = tts.speed.takeIf { it > 0f } ?: 1f
                            var sliderSpeed by remember(speed) { mutableStateOf(speed) }
                            Text("Reading speed: ${String.format(Locale.US, "%.2f", sliderSpeed)}×  ·  voice ${tts.voiceName ?: "automatic"} · ${tts.languageTag ?: ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = sliderSpeed,
                                onValueChange = { sliderSpeed = it },
                                onValueChangeFinished = { viewModel.ttsSetSpeed(sliderSpeed) },
                                valueRange = 0.5f..2.5f,
                                steps = 7,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Follow playback (auto page navigation)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Switch(checked = state.followPlayback, onCheckedChange = viewModel::setFollowPlayback)
                            }
                        }
                    }

                    // ---------------- Environment
                    item { MenuSection("Environment") }
                    item {
                        MenuCard {
                            MenuChipRow(
                                options = listOf(
                                    ReadingMode.AR to "AR",
                                    ReadingMode.VIRTUAL_IMMERSIVE to "Virtual",
                                ),
                                selected = state.mode,
                                onSelect = viewModel::switchMode,
                            )
                            Text(
                                if (state.mode == ReadingMode.VIRTUAL_IMMERSIVE) "Camera-less virtual environment: no camera, no photographic scenery. Position changes only through software locomotion." else "AR: real camera background rendered by ARCore; pages anchored on detected surfaces.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            MenuChipRow(
                                options = SpatialBackground.entries.map { it to it.label },
                                selected = state.prefs.background,
                                onSelect = viewModel::setBackground,
                            )
                            MenuChipRow(
                                options = PhysicalTrackingMode.entries.map { it to it.label },
                                selected = state.prefs.trackingMode,
                                onSelect = viewModel::setTrackingMode,
                            )
                            Text("Menu position", style = MaterialTheme.typography.labelSmall)
                            MenuChipRow(
                                options = SpatialMenuPosition.entries.map { it to it.label },
                                selected = state.prefs.menuPosition,
                                onSelect = viewModel::setMenuPosition,
                            )
                            MenuButtonRow {
                                OutlinedButton(onClick = onOpenSettings) { Text("Settings") }
                                OutlinedButton(onClick = { viewModel.setMenuVisible(false) }) { Text("Hide menu") }
                                OutlinedButton(onClick = onBackToStandard) { Text("Exit spatial") }
                            }
                            OutlinedButton(onClick = onBackToStandard, modifier = Modifier.fillMaxWidth()) { Text("Return to standard reading") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuSection(title: String) {
    Text(
        title.uppercase(Locale.ROOT),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun MenuCard(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

@Composable
private fun MenuButtonRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun SmallButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun <T> MenuChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}

@Composable
private fun MenuSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableStateOf(value) }
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Slider(
            value = local.coerceIn(range.start, range.endInclusive),
            onValueChange = { local = it },
            onValueChangeFinished = { onChange(local) },
            valueRange = range,
        )
    }
}

// -------------------------------------------------------------------- sheets and dialogs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpatialSearchSheet(
    state: SpatialUiState,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenHit: (com.pdfreader.core.common.model.SearchHit) -> Unit,
    onClearHighlights: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Search in document", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Word or phrase") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = onSubmit) { Text("Search") }
            }
            if (state.highlightedBlocks.isNotEmpty()) {
                TextButton(onClick = onClearHighlights) { Text("Clear page highlights") }
            }
            if (state.searchRunning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (!state.searchRunning && state.searchQuery.isNotBlank() && state.searchResults.isEmpty()) {
                Text(
                    "No matches found. Scanned pages may need OCR first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(state.searchResults, key = { it.blockId + ":" + it.pageIndex + ":" + it.score }) { hit ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onOpenHit(hit) }.padding(vertical = 10.dp),
                    ) {
                        Text("Page ${hit.pageIndex + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(hit.originalText.take(180), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpatialTocSheet(
    state: SpatialUiState,
    onJump: (Int) -> Unit,
    onBuild: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Table of contents", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (state.structureBuilding) {
                Text(state.structureProgress?.let { "Analysing document structure… ${it.first}/${it.second} pages" } ?: "Analysing document structure…", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
            if (state.sections.isEmpty() && !state.structureBuilding) {
                Text("No table of contents is available yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                Button(onClick = onBuild, modifier = Modifier.padding(bottom = 8.dp)) { Text("Build structure") }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(state.sections, key = { it.id }) { section ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onJump(section.startPage) }
                            .padding(start = ((section.level - 1).coerceIn(0, 5) * 18).dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                    ) {
                        Text(section.title, style = if (section.level <= 1) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium, fontWeight = if (section.level <= 1) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("Page ${section.startPage + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpatialThumbnailsSheet(
    state: SpatialUiState,
    loadThumbnail: suspend (Int, Float) -> Bitmap?,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Text("Pages", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items((0 until state.pageCount).toList(), key = { it }) { page ->
                    val aspect = state.pageAspects[page] ?: 1.414f
                    var bitmap by remember(page, state.document?.id) { mutableStateOf<ImageBitmap?>(null) }
                    LaunchedEffect(page, state.document?.id) {
                        bitmap = loadThumbnail(page, aspect)?.asImageBitmap()
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { onJump(page) },
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            border = if (page == state.currentPage) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f / aspect.coerceIn(0.3f, 2.5f)),
                        ) {
                            val bmp = bitmap
                            if (bmp != null) {
                                Image(bitmap = bmp, contentDescription = "Page ${page + 1}", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("${page + 1}", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                        Text("Page ${page + 1}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpatialAnnotationsSheet(
    state: SpatialUiState,
    onJump: (Int) -> Unit,
    onDeleteAnnotation: (String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Annotations & bookmarks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (state.annotations.isEmpty() && state.bookmarks.isEmpty()) {
                Text("No annotations or bookmarks yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 16.dp))
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(state.annotations, key = { "a:${it.id}" }) { a ->
                    Row(Modifier.fillMaxWidth().clickable { onJump(a.pageIndex) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${if (a.type == AnnotationType.HIGHLIGHT) "Highlight" else "Note"} · page ${a.pageIndex + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(a.note ?: a.text ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { onDeleteAnnotation(a.id) }) { Text("Delete") }
                    }
                    HorizontalDivider()
                }
                items(state.bookmarks, key = { "b:${it.id}" }) { b ->
                    Row(Modifier.fillMaxWidth().clickable { onJump(b.pageIndex) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Bookmark · page ${b.pageIndex + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(b.snippet ?: b.label, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { onDeleteBookmark(b.id) }) { Text("Delete") }
                    }
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpatialBookmarksSheet(
    state: SpatialUiState,
    onJump: (Int) -> Unit,
    onAddPage: () -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bookmarks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Button(onClick = onAddPage) { Text("Bookmark page ${state.currentPage + 1}") }
            }
            Spacer(Modifier.height(8.dp))
            if (state.bookmarks.isEmpty()) {
                Text("No bookmarks yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 16.dp))
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                items(state.bookmarks, key = { it.id }) { b ->
                    Row(Modifier.fillMaxWidth().clickable { onJump(b.pageIndex) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Page ${b.pageIndex + 1} · ${b.kind.name.lowercase()}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(b.snippet ?: b.label, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { onDelete(b.id) }) { Text("Delete") }
                    }
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun VoicePickerDialog(
    voices: List<TtsVoiceInfo>,
    currentVoice: String?,
    onSelect: (SpeechLanguage, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val supported = voices.filter { v ->
        SpeechLanguage.entries.any { it.language == v.language && it.region == v.region }
    }.sortedWith(compareBy({ it.language }, { it.region }, { it.name }))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Voice selection") },
        text = {
            Column {
                Text(
                    "Only pt-PT, en-US and en-GB voices are supported. Current: ${currentVoice ?: "automatic"}. Network voices are not selected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { onSelect(SpeechLanguage.PT_PT, null); onSelect(SpeechLanguage.EN_US, null); onSelect(SpeechLanguage.EN_GB, null); onDismiss() }) {
                    Text("Restore automatic voice selection")
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(supported, key = { it.language + it.region + it.name }) { v ->
                        val lang = SpeechLanguage.fromTag("${v.language}-${v.region}")
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                if (lang != null) onSelect(lang, v.name)
                                onDismiss()
                            }.padding(vertical = 7.dp),
                        ) {
                            Text(v.name, style = MaterialTheme.typography.bodyMedium, fontWeight = if (v.name == currentVoice) FontWeight.SemiBold else FontWeight.Normal)
                            Text(
                                "${v.localeTag} · ${v.gender.label} · ${if (v.requiresNetwork) "network" else "offline"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun NoteDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add note") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Note") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun GoToPageDialog(pageCount: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var value by remember { mutableStateOf("") }
    val parsed = value.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { v -> value = v.filter { it.isDigit() }.take(6) },
                label = { Text("Page number (1–$pageCount)") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (parsed != null) onGo(parsed.coerceIn(1, pageCount.coerceAtLeast(1))) },
                enabled = parsed != null && pageCount > 0,
            ) { Text("Go") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
