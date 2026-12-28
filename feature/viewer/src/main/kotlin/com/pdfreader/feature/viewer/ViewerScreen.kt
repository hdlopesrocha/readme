package com.pdfreader.feature.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdfreader.core.common.model.Annotation
import com.pdfreader.core.common.model.AnnotationType
import com.pdfreader.core.common.model.BlockType
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.BookmarkKind
import com.pdfreader.core.common.model.FitMode
import com.pdfreader.core.common.model.HighlightBox
import com.pdfreader.core.common.model.HighlightColor
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ReadingMode
import com.pdfreader.core.common.model.ReaderTheme
import com.pdfreader.core.common.model.SnippetSegment
import com.pdfreader.core.common.model.TextBlock
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.common.model.ViewerMode
import com.pdfreader.core.common.port.TtsHighlight
import com.pdfreader.core.common.port.TtsPlayerSnapshot
import com.pdfreader.core.common.port.TtsPortBackend
import com.pdfreader.core.common.port.TtsPortStatus
import com.pdfreader.core.common.text.SnippetParser
import com.pdfreader.core.designsystem.EmptyState
import com.pdfreader.core.designsystem.Formats
import com.pdfreader.core.designsystem.ReaderColorFilters
import com.pdfreader.core.designsystem.isDark
import com.pdfreader.core.designsystem.resolve
import com.pdfreader.core.pdfengine.engine.PdfHandle
import com.pdfreader.core.pdfengine.tiles.TileGrid
import com.pdfreader.core.pdfengine.tiles.TileKey
import com.pdfreader.core.pdfengine.tiles.TileLevel
import com.pdfreader.core.pdfengine.tiles.TileRenderController
import com.pdfreader.core.pdfengine.tiles.TileSpec
import com.pdfreader.core.pdfengine.tiles.TileTier
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private fun quantize(value: Float): Float = (kotlin.math.round(value * 20f) / 20f).coerceIn(0f, 1f)

/**
 * Aspect ratio (height / width) for [page]. Uses the already-measured aspect of the current
 * or any other loaded page as fallback so freshly composed pages do not change height (and
 * jump the scroll position) when their own page info arrives.
 */
private fun ViewerUiState.aspectFor(page: Int): Float {
    pageInfos[page]?.aspectRatio?.let { return it.coerceIn(0.2f, 8f) }
    pageInfos[currentPage]?.aspectRatio?.let { return it.coerceIn(0.2f, 8f) }
    pageInfos.values.firstOrNull()?.aspectRatio?.let { return it.coerceIn(0.2f, 8f) }
    return 1.414f
}

private fun HighlightColor.toColor(): Color = when (this) {
    HighlightColor.YELLOW -> Color(0xFFFFD54F)
    HighlightColor.GREEN -> Color(0xFF66BB6A)
    HighlightColor.BLUE -> Color(0xFF42A5F5)
    HighlightColor.RED -> Color(0xFFEF5350)
}

@Composable
fun ViewerRoute(
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenSpatial: (documentId: String, page: Int, mode: ReadingMode) -> Unit,
    viewModel: ViewerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tts by viewModel.ttsSnapshot.collectAsStateWithLifecycle()
    val highlight by viewModel.ttsHighlight.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.saveProgressNow()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onLeaving()
        }
    }
    ViewerScreen(
        state = state,
        tts = tts,
        highlight = highlight,
        viewModel = viewModel,
        onBack = onBack,
        onOpenPlayer = onOpenPlayer,
        onOpenSpatial = { mode -> onOpenSpatial(viewModel.documentId, state.currentPage, mode) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    state: ViewerUiState,
    tts: TtsPlayerSnapshot,
    highlight: TtsHighlight?,
    viewModel: ViewerViewModel,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenSpatial: (ReadingMode) -> Unit,
) {
    val appDark = state.appThemeMode.isDark()
    val resolvedReader = state.readerTheme.resolve(appDark)
    val colorFilter = ReaderColorFilters.filterFor(resolvedReader)

    var showToc by remember { mutableStateOf(false) }
    var showThumbs by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showAnnotations by remember { mutableStateOf(false) }
    var showGoTo by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showSpatialDialog by remember { mutableStateOf(false) }
    var annotationMode by remember { mutableStateOf(false) }
    var annotationColor by remember { mutableStateOf(HighlightColor.YELLOW) }
    var noteTarget by remember { mutableStateOf<Triple<Int, PageRect, TextBlock?>?>(null) }
    var viewportPx by remember { mutableStateOf(IntSize.Zero) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.toast) {
        state.toast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissToast()
        }
    }

    val ttsForDoc = tts.documentId != null && tts.documentId == state.document?.id
    val ttsActiveForDoc = ttsForDoc && tts.isActive
    val ttsReading = ttsForDoc && (tts.status == TtsPortStatus.PLAYING || tts.status == TtsPortStatus.PREPARING)
    val showTtsBar = ttsForDoc && (tts.isActive || tts.status == TtsPortStatus.ERROR)
    val selectedBlock = state.selectedBlock
    val selectedPage = state.selectedBlockPage

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                title = {
                    Column {
                        Text(
                            state.document?.title ?: state.document?.displayName ?: "Document",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (state.pageCount > 0) {
                            val engine = state.engineType?.let { " · $it" } ?: ""
                            Text(
                                "Page ${state.currentPage + 1} of ${state.pageCount}$engine",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    // Visible read-aloud entry point: starts TTS at the current PDF page (or
                    // pauses/resumes an active session for this document).
                    IconButton(
                        onClick = {
                            if (ttsActiveForDoc) viewModel.ttsTogglePlayPause() else viewModel.ttsSeekToCurrentPage()
                        },
                    ) {
                        Icon(
                            imageVector = when {
                                ttsReading -> Icons.Filled.Pause
                                ttsActiveForDoc -> Icons.Filled.PlayArrow
                                else -> Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = when {
                                ttsReading -> "Pause reading aloud"
                                ttsActiveForDoc -> "Resume reading aloud"
                                else -> "Read aloud"
                            },
                            tint = if (ttsActiveForDoc) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            val preferred = state.spatialReadingMode
                            if (preferred == ReadingMode.AR || preferred == ReadingMode.VIRTUAL_IMMERSIVE) {
                                onOpenSpatial(preferred)
                            } else {
                                showSpatialDialog = true
                            }
                        },
                    ) {
                        Icon(Icons.Filled.ViewInAr, contentDescription = "Spatial reading")
                    }
                    IconButton(onClick = { showSearch = true }) { Icon(Icons.Filled.Search, contentDescription = "Search in document") }
                    IconButton(onClick = { viewModel.addPageBookmark() }) {
                        val hasPageBookmark = state.bookmarks.any { it.pageIndex == state.currentPage && it.kind == BookmarkKind.PAGE }
                        Icon(if (hasPageBookmark) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, contentDescription = "Bookmark page")
                    }
                    IconButton(onClick = { annotationMode = !annotationMode; if (annotationMode) viewModel.clearSelection() }) {
                        Icon(
                            Icons.Filled.Highlight,
                            contentDescription = "Annotate",
                            tint = if (annotationMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box {
                        IconButton(onClick = { showMore = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More options") }
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            DropdownMenuItem(
                                text = { Text("Table of contents") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                                onClick = { showMore = false; showToc = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Page thumbnails") },
                                leadingIcon = { Icon(Icons.Filled.GridView, contentDescription = null) },
                                onClick = { showMore = false; showThumbs = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Annotations & bookmarks") },
                                leadingIcon = { Icon(Icons.Filled.Comment, contentDescription = null) },
                                onClick = { showMore = false; showAnnotations = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Go to page…") },
                                leadingIcon = { Icon(Icons.Filled.Numbers, contentDescription = null) },
                                onClick = { showMore = false; showGoTo = true },
                            )
                            HorizontalDivider()
                            MenuLabel("Reading mode")
                            ViewerMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text((if (mode == state.viewerMode) "✓ " else "   ") + mode.label) },
                                    onClick = { viewModel.setViewerMode(mode); showMore = false },
                                )
                            }
                            HorizontalDivider()
                            MenuLabel("Zoom")
                            DropdownMenuItem(text = { Text("   Zoom in") }, onClick = { viewModel.zoomBy(1.25f); showMore = false })
                            DropdownMenuItem(text = { Text("   Zoom out") }, onClick = { viewModel.zoomBy(0.8f); showMore = false })
                            DropdownMenuItem(text = { Text((if (state.fitMode == FitMode.FIT_WIDTH) "✓ " else "   ") + "Fit width") }, onClick = { viewModel.fitWidth(); showMore = false })
                            DropdownMenuItem(
                                text = { Text((if (state.fitMode == FitMode.FIT_PAGE) "✓ " else "   ") + "Fit page") },
                                onClick = { viewModel.fitPage(viewportPx.width.toFloat(), viewportPx.height.toFloat()); showMore = false },
                            )
                            HorizontalDivider()
                            MenuLabel("Speech")
                            DropdownMenuItem(
                                text = { Text("Read aloud from page ${state.currentPage + 1}") },
                                leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                                onClick = { viewModel.ttsSeekToCurrentPage(); showMore = false },
                            )
                            HorizontalDivider()
                            MenuLabel("Spatial reading")
                            DropdownMenuItem(
                                text = { Text("Augmented Reality (AR) reading") },
                                onClick = { showMore = false; onOpenSpatial(ReadingMode.AR) },
                            )
                            DropdownMenuItem(
                                text = { Text("Virtual immersive reading") },
                                onClick = { showMore = false; onOpenSpatial(ReadingMode.VIRTUAL_IMMERSIVE) },
                            )
                            HorizontalDivider()
                            MenuLabel("Page appearance")
                            ReaderTheme.entries.forEach { theme ->
                                DropdownMenuItem(
                                    text = { Text((if (theme == state.readerTheme) "✓ " else "   ") + theme.label) },
                                    onClick = { viewModel.setReaderTheme(theme); showMore = false },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(if (annotationMode) "Exit annotation mode" else "Annotation mode (drag to highlight)") },
                                onClick = { annotationMode = !annotationMode; showMore = false },
                            )
                            DropdownMenuItem(
                                text = { Text(if (state.isFavorite) "Remove from favourites" else "Add to favourites") },
                                onClick = { viewModel.toggleFavorite(); showMore = false },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            // The activity draws edge-to-edge and AppNavigation hides its own bottom bar on
            // the viewer route, so the viewer bottom bars must inset themselves above the
            // system navigation bar; otherwise the TTS "Read page N" row and paragraph
            // actions sit underneath the OS navigation buttons.
            Column(Modifier.navigationBarsPadding()) {
                if (selectedBlock != null && selectedPage != null) {
                    BlockActionBar(
                        block = selectedBlock,
                        onRead = { viewModel.readFromBlock(selectedBlock, selectedPage) },
                        onHighlight = { color -> viewModel.addHighlight(selectedPage, listOf(selectedBlock.bounds), color, selectedBlock.text, selectedBlock.id) },
                        onNote = { noteTarget = Triple(selectedPage, selectedBlock.bounds, selectedBlock) },
                        onBookmark = { viewModel.addPassageBookmark(selectedBlock, selectedPage) },
                        onDismiss = viewModel::clearSelection,
                    )
                }
                if (showTtsBar) {
                    ViewerTtsBar(
                        tts = tts,
                        highlight = highlight,
                        currentPage = state.currentPage,
                        onSeekToPage = { viewModel.ttsSeekToCurrentPage() },
                        onToggle = { viewModel.ttsTogglePlayPause() },
                        onStop = { viewModel.ttsStop() },
                        onPrevious = { viewModel.ttsPreviousChunk() },
                        onNext = { viewModel.ttsNextChunk() },
                        onBookmark = { viewModel.addTtsPassageBookmark(tts) },
                        onOpenPlayer = onOpenPlayer,
                        onDismissError = { viewModel.ttsResume() },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (annotationMode) {
                AnnotationToolbar(
                    selected = annotationColor,
                    onSelect = { annotationColor = it },
                    onDone = { annotationMode = false },
                )
            }
            val error = state.error
            val handle = viewModel.currentHandle()
            when {
                error != null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            icon = Icons.Filled.ErrorOutline,
                            title = "Cannot open document",
                            message = error,
                            actionLabel = "Go back",
                            onAction = onBack,
                        )
                    }
                }
                state.loading || handle == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                state.pageCount <= 0 -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(icon = Icons.Filled.ErrorOutline, title = "Empty document", message = "This PDF has no pages.")
                    }
                }
                else -> {
                    when (state.viewerMode) {
                        ViewerMode.SINGLE_PAGE -> SinglePageViewer(
                            state, viewModel, handle, resolvedReader, colorFilter, annotationMode, annotationColor, highlight,
                            onViewportSize = { viewportPx = it },
                        )
                        ViewerMode.TWO_PAGE -> TwoPageViewer(
                            state, viewModel, handle, resolvedReader, colorFilter, annotationMode, annotationColor, highlight,
                            onViewportSize = { viewportPx = it },
                        )
                        ViewerMode.CONTINUOUS -> ContinuousViewer(
                            state, viewModel, handle, resolvedReader, colorFilter, annotationMode, annotationColor, highlight,
                            onViewportSize = { viewportPx = it },
                        )
                    }
                }
            }
        }
    }

    if (showSearch) {
        DocumentSearchSheet(
            state = state,
            onQueryChange = viewModel::onSearchQueryChange,
            onSubmit = { viewModel.submitSearch() },
            onOpenHit = { viewModel.openSearchHit(it); showSearch = false },
            onClearHighlights = viewModel::clearSearchHighlights,
            onDismiss = { showSearch = false },
        )
    }
    if (showToc) {
        TocSheet(
            state = state,
            onJump = { viewModel.jumpToPage(it); showToc = false },
            onBuild = viewModel::buildStructureNow,
            onDismiss = { showToc = false },
        )
    }
    if (showThumbs) {
        val h = viewModel.currentHandle()
        if (h != null) {
            ThumbnailsSheet(
                state = state,
                handle = h,
                tileController = viewModel.tileController,
                onJump = { viewModel.jumpToPage(it); showThumbs = false },
                onDismiss = { showThumbs = false },
            )
        }
    }
    if (showAnnotations) {
        AnnotationsSheet(
            state = state,
            onJump = { viewModel.jumpToPage(it); showAnnotations = false },
            onDeleteAnnotation = viewModel::deleteAnnotation,
            onDeleteBookmark = viewModel::deleteBookmark,
            onDismiss = { showAnnotations = false },
        )
    }
    noteTarget?.let { (page, rect, block) ->
        NoteDialog(
            initialText = "",
            title = "Add note",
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
    if (showSpatialDialog) {
        AlertDialog(
            onDismissRequest = { showSpatialDialog = false },
            title = { Text("Spatial reading") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a spatial environment. Standard reading stays available at any time.")
                    Button(
                        onClick = { showSpatialDialog = false; onOpenSpatial(ReadingMode.AR) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Augmented Reality (AR)") }
                    Button(
                        onClick = { showSpatialDialog = false; onOpenSpatial(ReadingMode.VIRTUAL_IMMERSIVE) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Virtual immersive (no camera)") }
                }
            },
            confirmButton = { TextButton(onClick = { showSpatialDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun AnnotationToolbar(selected: HighlightColor, onSelect: (HighlightColor) -> Unit, onDone: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Drag on a page to highlight", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            HighlightColor.entries.forEach { color ->
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(color.toColor())
                        .border(if (color == selected) 2.dp else 1.dp, if (color == selected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.2f), CircleShape)
                        .clickable { onSelect(color) },
                )
            }
            TextButton(onClick = onDone) { Text("Done") }
        }
    }
}

// -------------------------------------------------------------------- continuous viewer

@Composable
private fun ContinuousViewer(
    state: ViewerUiState,
    viewModel: ViewerViewModel,
    handle: PdfHandle,
    resolvedReader: ReaderTheme,
    colorFilter: ColorFilter?,
    annotationMode: Boolean,
    annotationColor: HighlightColor,
    highlight: TtsHighlight?,
    onViewportSize: (IntSize) -> Unit,
) {
    val density = LocalDensity.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.currentPage.coerceAtLeast(0))
    val viewportState = remember { mutableStateOf(IntSize.Zero) }
    val panXState = remember { mutableFloatStateOf(0f) }
    val background = ReaderColorFilters.backgroundFor(resolvedReader)
    val zoom = state.zoom
    val highlightForDoc = highlight?.takeIf { it.documentId == state.document?.id }

    LaunchedEffect(viewModel) {
        viewModel.jumpEvents.collect { page ->
            if (page in 0 until state.pageCount) listState.scrollToItem(page)
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { page ->
            if (page in 0 until state.pageCount) viewModel.onPageChanged(page)
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.firstVisibleItemIndex }.collect { (scrolling, page) ->
            if (!scrolling && page in 0 until state.pageCount) viewModel.onManualScrollAway(page)
        }
    }
    LaunchedEffect(highlightForDoc?.pageIndex, highlightForDoc?.chunkId, state.followPlayback) {
        val page = highlightForDoc?.pageIndex ?: return@LaunchedEffect
        if (state.followPlayback && page in 0 until state.pageCount && listState.firstVisibleItemIndex != page) {
            listState.animateScrollToItem(page)
        }
    }

    val viewport = viewportState.value
    val viewportWidthPx = viewport.width
    val viewportHeightPx = viewport.height
    val pageWidthPx = (viewportWidthPx * zoom).toInt().coerceAtLeast(1)
    val maxPanX = ((pageWidthPx - viewportWidthPx).coerceAtLeast(0)) / 2f

    LaunchedEffect(zoom, viewportWidthPx) {
        if (viewportWidthPx > 0) {
            val maxPan = ((viewportWidthPx * zoom - viewportWidthPx).coerceAtLeast(0f)) / 2f
            panXState.floatValue = panXState.floatValue.coerceIn(-maxPan, maxPan)
        }
    }

    // Horizontal single-finger scrolling with live bounds derived from the current zoom.
    val horizontalScrollState = rememberScrollableState { delta ->
        val vpW = viewportState.value.width.toFloat()
        val currentZoom = viewModel.state.value.zoom
        val maxPan = ((vpW * currentZoom - vpW).coerceAtLeast(0f)) / 2f
        val old = panXState.floatValue.coerceIn(-maxPan, maxPan)
        val next = (old - delta).coerceIn(-maxPan, maxPan)
        panXState.floatValue = next
        old - next
    }
    val flingBehavior = ScrollableDefaults.flingBehavior()

    val zoomPanModifier = rememberZoomPanModifier(allowSingleFingerPan = false) { zoomFactor, pan, centroid ->
        val vp = viewportState.value
        if (vp.width > 0 && vp.height > 0) {
            val vpW = vp.width.toFloat()
            val oldZoom = viewModel.state.value.zoom
            val newZoom = (oldZoom * zoomFactor).coerceIn(0.4f, 5f)
            val appliedFactor = if (oldZoom > 0f) newZoom / oldZoom else 1f
            val oldPageW = vpW * oldZoom
            val newPageW = vpW * newZoom

            // Keep the content point under the fingers anchored horizontally.
            val oldMaxPan = ((oldPageW - vpW) / 2f).coerceAtLeast(0f)
            val oldPan = panXState.floatValue.coerceIn(-oldMaxPan, oldMaxPan)
            val oldLeft = (vpW - oldPageW) / 2f + oldPan
            val nx = if (oldPageW > 0f) ((centroid.x - oldLeft) / oldPageW).coerceIn(0f, 1f) else 0f
            val newMaxPan = ((newPageW - vpW) / 2f).coerceAtLeast(0f)
            val desiredLeft = centroid.x + pan.x - nx * newPageW
            panXState.floatValue = if (newMaxPan > 0f) {
                (desiredLeft - (vpW - newPageW) / 2f).coerceIn(-newMaxPan, newMaxPan)
            } else {
                0f
            }
            viewModel.setZoom(newZoom)

            // Keep the content point under the fingers anchored vertically too. LazyColumn lays
            // pages out at the new width, so request the scroll position that puts the anchor
            // item back under the moved centroid.
            if (appliedFactor != 1f || pan.y != 0f) {
                val visibleItems = listState.layoutInfo.visibleItemsInfo
                if (visibleItems.isNotEmpty()) {
                    val cy = centroid.y
                    val anchor = visibleItems.firstOrNull { cy >= it.offset && cy < it.offset + it.size }
                        ?: visibleItems.minByOrNull { item -> abs(item.offset + item.size / 2f - cy) }
                    if (anchor != null && anchor.size > 0) {
                        val fraction = ((cy - anchor.offset) / anchor.size).coerceIn(0f, 1f)
                        val newAnchorSize = anchor.size * appliedFactor
                        val desiredTop = cy + pan.y - fraction * newAnchorSize
                        val firstIndex = listState.firstVisibleItemIndex
                        val firstInfo = visibleItems.firstOrNull { it.index == firstIndex } ?: visibleItems.first()
                        // For the first visible item: placement offset = -scrollOffset + shift.
                        val shift = firstInfo.offset + listState.firstVisibleItemScrollOffset
                        val targetScroll = (shift - desiredTop).roundToInt()
                        if (anchor.index != firstIndex || targetScroll != listState.firstVisibleItemScrollOffset) {
                            listState.requestScrollToItem(anchor.index, targetScroll)
                        }
                    }
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(background)
            .clipToBounds()
            .onSizeChanged { viewportState.value = it; onViewportSize(it) }
            .then(zoomPanModifier)
            .scrollable(
                state = horizontalScrollState,
                orientation = Orientation.Horizontal,
                flingBehavior = flingBehavior,
            ),
    ) {
        if (viewportWidthPx > 0 && viewportHeightPx > 0) {
            val level = TileLevel.forDisplayWidth(pageWidthPx)
            val pageWidthDp = with(density) { pageWidthPx.toDp() }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .offset {
                        val pan = panXState.floatValue.coerceIn(-maxPanX, maxPanX)
                        IntOffset(((viewportWidthPx - pageWidthPx) / 2f + pan).roundToInt(), 0)
                    }
                    // requiredWidth, not width: the zoomed page column is wider than the viewport
                    // and a regular width modifier would be clamped to the parent's max width.
                    .requiredWidth(pageWidthDp)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                // Generous bottom padding lets the last pages scroll up to the top of the
                // viewport, so jumpToPage(lastPage) aligns the target page and the current
                // page indicator shows the requested page.
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = with(density) { (viewportHeightPx * 0.75f).toDp() },
                ),
            ) {
                items(state.pageCount, key = { it }) { page ->
                    val aspect = state.aspectFor(page)
                    val visible by remember(page, aspect, viewportWidthPx, viewportHeightPx, zoom) {
                        derivedStateOf {
                            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }
                            val size = info?.size ?: 0
                            val y0: Float
                            val y1: Float
                            if (info != null && size > 0) {
                                val top = (-info.offset).coerceIn(0, size).toFloat() / size
                                val bottom = (-info.offset + viewportHeightPx).coerceIn(0, size).toFloat() / size
                                y0 = top
                                y1 = bottom.coerceAtLeast(top + 0.02f).coerceAtMost(1f)
                            } else {
                                y0 = 0f
                                y1 = 1f
                            }
                            val pagePx = (viewportWidthPx * zoom).coerceAtLeast(1f)
                            val maxPan = ((pagePx - viewportWidthPx) / 2f).coerceAtLeast(0f)
                            val pan = panXState.floatValue.coerceIn(-maxPan, maxPan)
                            val left = (viewportWidthPx - pagePx) / 2f + pan
                            val x0 = (-left / pagePx).coerceIn(0f, 1f)
                            val x1 = ((-left + viewportWidthPx) / pagePx).coerceIn(x0, 1f)
                            PageRect(quantize(x0), quantize(y0), quantize(x1).coerceAtLeast(quantize(x0) + 0.04f).coerceAtMost(1f), quantize(y1))
                        }
                    }
                    LaunchedEffect(page, aspect) {
                        viewModel.ensurePageInfo(page)
                        viewModel.ensurePageBlocks(page)
                    }
                    PageSurface(
                        page = page,
                        aspect = aspect,
                        tileLevel = level,
                        visible = visible,
                        handle = handle,
                        tileController = viewModel.tileController,
                        state = state,
                        colorFilter = colorFilter,
                        annotationMode = annotationMode,
                        annotationColor = annotationColor,
                        highlight = highlightForDoc,
                        onTap = { x, y -> viewModel.onPageTap(page, x, y) },
                        onDoubleTap = { viewModel.toggleDoubleTapZoom() },
                        onAddHighlight = { rect -> viewModel.addHighlight(page, listOf(rect), annotationColor) },
                        modifier = Modifier.width(pageWidthDp),
                    )
                }
            }
        }
        val hlPage = highlightForDoc?.pageIndex
        if (hlPage != null && !state.followPlayback && hlPage != state.currentPage) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
                    .clickable {
                        viewModel.setFollowPlayback(true)
                        viewModel.jumpToPage(hlPage)
                    },
            ) {
                Text(
                    "Follow playback · page ${hlPage + 1}",
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

// -------------------------------------------------------------------- single page viewer

@Composable
private fun SinglePageViewer(
    state: ViewerUiState,
    viewModel: ViewerViewModel,
    handle: PdfHandle,
    resolvedReader: ReaderTheme,
    colorFilter: ColorFilter?,
    annotationMode: Boolean,
    annotationColor: HighlightColor,
    highlight: TtsHighlight?,
    onViewportSize: (IntSize) -> Unit,
) {
    val density = LocalDensity.current
    val pagerState = rememberPagerState(initialPage = state.currentPage.coerceIn(0, (state.pageCount - 1).coerceAtLeast(0)), pageCount = { state.pageCount })
    val offsetState = remember { mutableStateOf(Offset.Zero) }
    val containerState = remember { mutableStateOf(IntSize.Zero) }
    val zoom = state.zoom
    val background = ReaderColorFilters.backgroundFor(resolvedReader)
    val highlightForDoc = highlight?.takeIf { it.documentId == state.document?.id }

    LaunchedEffect(viewModel) {
        viewModel.jumpEvents.collect { page -> if (page in 0 until state.pageCount) pagerState.animateScrollToPage(page) }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.distinctUntilChanged().collect { page ->
            if (page in 0 until state.pageCount) viewModel.onPageChanged(page)
        }
    }
    LaunchedEffect(highlightForDoc?.pageIndex, highlightForDoc?.chunkId, state.followPlayback) {
        val page = highlightForDoc?.pageIndex ?: return@LaunchedEffect
        if (state.followPlayback && page in 0 until state.pageCount && pagerState.currentPage != page) {
            pagerState.animateScrollToPage(page)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress to pagerState.currentPage }.collect { (scrolling, page) ->
            if (!scrolling && page in 0 until state.pageCount) viewModel.onManualScrollAway(page)
        }
    }
    LaunchedEffect(pagerState.currentPage) { offsetState.value = Offset.Zero }

    fun basePageSize(): Size {
        val cw = containerState.value.width.toFloat()
        val ch = containerState.value.height.toFloat()
        if (cw <= 0f || ch <= 0f) return Size.Zero
        val aspect = viewModel.state.value.aspectFor(pagerState.currentPage)
        val pageW = min(cw, ch / aspect)
        return Size(pageW, pageW * aspect)
    }

    LaunchedEffect(zoom, containerState.value) {
        val vp = containerState.value
        if (vp.width > 0 && vp.height > 0) {
            offsetState.value = if (zoom <= 1.01f) {
                Offset.Zero
            } else {
                clampOffset(offsetState.value, zoom, basePageSize(), Size(vp.width.toFloat(), vp.height.toFloat()))
            }
        }
    }

    val zoomPanModifier = rememberZoomPanModifier(allowSingleFingerPan = zoom > 1.01f) { zoomFactor, pan, centroid ->
        val vp = containerState.value
        if (vp.width > 0 && vp.height > 0) {
            val result = applyZoomPan(
                zoom = viewModel.state.value.zoom,
                offset = offsetState.value,
                contentSize = basePageSize(),
                viewportSize = Size(vp.width.toFloat(), vp.height.toFloat()),
                zoomFactor = zoomFactor,
                pan = pan,
                centroid = centroid,
                minZoom = 0.4f,
                maxZoom = 5f,
            )
            viewModel.setZoom(result.zoom)
            offsetState.value = result.offset
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(background)
            .onSizeChanged { containerState.value = it; onViewportSize(it) }
            .then(zoomPanModifier),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            key = { it },
        ) { page ->
            val aspect = state.aspectFor(page)
            LaunchedEffect(page, aspect) {
                viewModel.ensurePageInfo(page)
                viewModel.ensurePageBlocks(page)
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val availW = maxWidth
                val availH = maxHeight
                val pageW = minOf(availW, availH / aspect)
                val pageH = pageW * aspect
                val baseWidthPx = with(density) { pageW.toPx() }
                val level = TileLevel.forDisplayWidth((baseWidthPx * zoom).toInt().coerceAtLeast(1))
                Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                val vp = containerState.value
                                val clamped = if (vp.width > 0 && vp.height > 0) {
                                    clampOffset(
                                        offsetState.value,
                                        zoom,
                                        Size(size.width, size.height),
                                        Size(vp.width.toFloat(), vp.height.toFloat()),
                                    )
                                } else {
                                    Offset.Zero
                                }
                                translationX = clamped.x
                                translationY = clamped.y
                            }
                            .width(pageW)
                            .height(pageH),
                    ) {
                        PageSurface(
                            page = page,
                            aspect = aspect,
                            tileLevel = level,
                            visible = PageRect.FULL,
                            handle = handle,
                            tileController = viewModel.tileController,
                            state = state,
                            colorFilter = colorFilter,
                            annotationMode = annotationMode,
                            annotationColor = annotationColor,
                            highlight = highlightForDoc,
                            onTap = { x, y -> viewModel.onPageTap(page, x, y) },
                            onDoubleTap = { viewModel.toggleDoubleTapZoom() },
                            onAddHighlight = { rect -> viewModel.addHighlight(page, listOf(rect), annotationColor) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------- two-page book viewer

@Composable
private fun TwoPageViewer(
    state: ViewerUiState,
    viewModel: ViewerViewModel,
    handle: PdfHandle,
    resolvedReader: ReaderTheme,
    colorFilter: ColorFilter?,
    annotationMode: Boolean,
    annotationColor: HighlightColor,
    highlight: TtsHighlight?,
    onViewportSize: (IntSize) -> Unit,
) {
    val density = LocalDensity.current
    val background = ReaderColorFilters.backgroundFor(resolvedReader)
    val highlightForDoc = highlight?.takeIf { it.documentId == state.document?.id }
    val offsetState = remember { mutableStateOf(Offset.Zero) }
    val containerState = remember { mutableStateOf(IntSize.Zero) }
    val zoom = state.zoom

    BoxWithConstraints(Modifier.fillMaxSize().onSizeChanged { containerState.value = it; onViewportSize(it) }) {
        val wideEnough = maxWidth >= 600.dp
        if (!wideEnough && !state.forceTwoPage) {
            Box(Modifier.fillMaxSize()) {
                SinglePageViewer(state, viewModel, handle, resolvedReader, colorFilter, annotationMode, annotationColor, highlight) {}
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.align(Alignment.TopCenter).padding(8.dp).clickable { viewModel.setForceTwoPage(true) },
                ) {
                    Text("Show two pages side by side", modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
            return@BoxWithConstraints
        }

        val spreads = remember(state.pageCount) {
            buildList {
                if (state.pageCount > 0) {
                    add(listOf(0))
                    var p = 1
                    while (p < state.pageCount) {
                        val spread = ArrayList<Int>()
                        spread.add(p)
                        if (p + 1 < state.pageCount) spread.add(p + 1)
                        add(spread)
                        p += 2
                    }
                }
            }
        }
        fun spreadOfPage(page: Int): Int = if (page <= 0) 0 else (page + 1) / 2
        val pagerState = rememberPagerState(initialPage = spreadOfPage(state.currentPage).coerceIn(0, (spreads.size - 1).coerceAtLeast(0)), pageCount = { spreads.size })
        LaunchedEffect(pagerState.currentPage) { offsetState.value = Offset.Zero }
        LaunchedEffect(viewModel) {
            viewModel.jumpEvents.collect { page -> if (spreads.isNotEmpty()) pagerState.animateScrollToPage(spreadOfPage(page).coerceIn(0, spreads.lastIndex)) }
        }
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.currentPage }.distinctUntilChanged().collect { idx ->
                val first = spreads.getOrNull(idx)?.firstOrNull() ?: return@collect
                viewModel.onPageChanged(first)
            }
        }
        LaunchedEffect(highlightForDoc?.pageIndex, highlightForDoc?.chunkId, state.followPlayback, spreads) {
            val page = highlightForDoc?.pageIndex ?: return@LaunchedEffect
            val target = spreadOfPage(page).coerceIn(0, (spreads.size - 1).coerceAtLeast(0))
            if (state.followPlayback && spreads.isNotEmpty() && pagerState.currentPage != target) pagerState.animateScrollToPage(target)
        }

        val gap = 6.dp
        val gapPx = with(density) { gap.toPx() }
        val marginHpx = with(density) { 24.dp.toPx() }
        val marginVpx = with(density) { 16.dp.toPx() }
        fun spreadContentSize(): Size {
            val cw = containerState.value.width.toFloat()
            val ch = containerState.value.height.toFloat()
            if (cw <= 0f || ch <= 0f) return Size.Zero
            val pages = spreads.getOrNull(pagerState.currentPage).orEmpty()
            if (pages.isEmpty()) return Size.Zero
            val aspects = pages.map { viewModel.state.value.aspectFor(it) }
            val availW = (cw - marginHpx).coerceAtLeast(1f)
            val availH = (ch - marginVpx).coerceAtLeast(1f)
            val widthUnits = aspects.sumOf { (1f / it).toDouble() }.toFloat().coerceAtLeast(0.01f)
            val pageHeight = minOf(availH, availW / widthUnits)
            val totalWidth = aspects.sumOf { (pageHeight / it).toDouble() }.toFloat() + gapPx * (pages.size - 1).coerceAtLeast(0)
            return Size(totalWidth, pageHeight)
        }

        LaunchedEffect(zoom, containerState.value) {
            val vp = containerState.value
            if (vp.width > 0 && vp.height > 0) {
                offsetState.value = if (zoom <= 1.01f) {
                    Offset.Zero
                } else {
                    clampOffset(offsetState.value, zoom, spreadContentSize(), Size(vp.width.toFloat(), vp.height.toFloat()))
                }
            }
        }

        val zoomPanModifier = rememberZoomPanModifier(allowSingleFingerPan = zoom > 1.01f) { zoomFactor, pan, centroid ->
            val vp = containerState.value
            if (vp.width > 0 && vp.height > 0) {
                val result = applyZoomPan(
                    zoom = viewModel.state.value.zoom,
                    offset = offsetState.value,
                    contentSize = spreadContentSize(),
                    viewportSize = Size(vp.width.toFloat(), vp.height.toFloat()),
                    zoomFactor = zoomFactor,
                    pan = pan,
                    centroid = centroid,
                    minZoom = 0.4f,
                    maxZoom = 5f,
                )
                viewModel.setZoom(result.zoom)
                offsetState.value = result.offset
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .background(background)
                .then(zoomPanModifier),
            key = { it },
        ) { spreadIndex ->
            val pages = spreads.getOrNull(spreadIndex).orEmpty()
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val availW = maxWidth - 24.dp
                val availH = maxHeight - 16.dp
                val aspects = pages.map { state.aspectFor(it) }
                val widthUnitsPerHeight = aspects.sumOf { (1f / it).toDouble() }.toFloat().coerceAtLeast(0.01f)
                val pageH = minOf(availH, availW / widthUnitsPerHeight)
                val widths = aspects.map { pageH / it }
                val contentWpx = with(density) { (widths.fold(0.dp) { acc, w -> acc + w } + gap * (pages.size - 1).coerceAtLeast(0)).toPx() }
                val contentHpx = with(density) { pageH.toPx() }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Row(
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                val vp = containerState.value
                                val clamped = if (vp.width > 0 && vp.height > 0) {
                                    clampOffset(
                                        offsetState.value,
                                        zoom,
                                        Size(contentWpx, contentHpx),
                                        Size(vp.width.toFloat(), vp.height.toFloat()),
                                    )
                                } else {
                                    Offset.Zero
                                }
                                translationX = clamped.x
                                translationY = clamped.y
                            },
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        pages.forEachIndexed { index, page ->
                            val aspect = aspects[index]
                            LaunchedEffect(page, aspect) {
                                viewModel.ensurePageInfo(page)
                                viewModel.ensurePageBlocks(page)
                            }
                            val baseWidthPx = with(density) { widths[index].toPx() }
                            PageSurface(
                                page = page,
                                aspect = aspect,
                                tileLevel = TileLevel.forDisplayWidth((baseWidthPx * zoom).toInt().coerceAtLeast(1)),
                                visible = PageRect.FULL,
                                handle = handle,
                                tileController = viewModel.tileController,
                                state = state,
                                colorFilter = colorFilter,
                                annotationMode = annotationMode,
                                annotationColor = annotationColor,
                                highlight = highlightForDoc,
                                onTap = { x, y -> viewModel.onPageTap(page, x, y) },
                                onDoubleTap = { viewModel.toggleDoubleTapZoom() },
                                onAddHighlight = { rect -> viewModel.addHighlight(page, listOf(rect), annotationColor) },
                                modifier = Modifier.width(widths[index]).height(pageH),
                            )
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------- page surface, tiles, overlays

@Composable
private fun PageSurface(
    page: Int,
    aspect: Float,
    tileLevel: TileLevel,
    visible: PageRect,
    handle: PdfHandle,
    tileController: TileRenderController,
    state: ViewerUiState,
    colorFilter: ColorFilter?,
    annotationMode: Boolean,
    annotationColor: HighlightColor,
    highlight: TtsHighlight?,
    onTap: (Float, Float) -> Unit,
    onDoubleTap: () -> Unit,
    onAddHighlight: (PageRect) -> Unit,
    modifier: Modifier = Modifier,
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val tiles = remember(handle.documentId, page, aspect, tileLevel, visible) {
        TileGrid.visibleTiles(handle.documentId, page, aspect, tileLevel, visible, marginTiles = 1)
    }
    val pageBlocks = state.pageBlocks[page].orEmpty()
    val pageAnnotations = remember(state.annotations, page) { state.annotations.filter { it.pageIndex == page } }
    val searchBlocks = pageBlocks.filter { it.id in state.highlightedBlocks }
    val ttsBoxes = remember(highlight, page) {
        highlight?.takeIf { it.documentId == handle.documentId }?.bounds?.filter { it.pageIndex == page } ?: emptyList()
    }
    var dragStart by remember(page, annotationMode) { mutableStateOf<Offset?>(null) }
    var dragCurrent by remember(page, annotationMode) { mutableStateOf<Offset?>(null) }
    val dragColor = annotationColor.toColor()

    BoxWithConstraints(
        modifier
            .testTag("pdf-page-$page")
            .aspectRatio(1f / aspect.coerceIn(0.2f, 8f))
            .background(Color.White)
            .clipToBounds()
            .onSizeChanged { boxSize = it },
    ) {
        val w = maxWidth
        val h = maxHeight
        for (tile in tiles) {
            // Stable key per tile: visibleTiles returns tiles ordered by distance from the
            // visible centre, so without a key a reorder would reset every TileImage's
            // remembered bitmap and restart its load, causing white flicker while scrolling.
            key(tile.key) {
                val region = tile.region
                Box(
                    Modifier
                        .offset(x = w * region.left, y = h * region.top)
                        .size(width = w * region.width, height = h * region.height),
                ) {
                    TileImage(handle, tile, tileController, Priority.P0, TileTier.VISIBLE, colorFilter)
                }
            }
        }
        // Overlays: annotations, search highlights, TTS highlight, drag preview.
        Canvas(Modifier.matchParentSize()) {
            val cw = size.width
            val ch = size.height
            for (annotation in pageAnnotations) {
                when (annotation.type) {
                    AnnotationType.HIGHLIGHT -> {
                        val color = (annotation.color ?: HighlightColor.YELLOW).toColor()
                        for (rect in annotation.rects) {
                            val topLeft = Offset(rect.left * cw, rect.top * ch)
                            val rectSize = Size(rect.width * cw, rect.height * ch)
                            drawRoundRect(color = color.copy(alpha = 0.38f), topLeft = topLeft, size = rectSize, cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f))
                        }
                    }
                    AnnotationType.NOTE -> {
                        for (rect in annotation.rects) {
                            val center = Offset(rect.centerX * cw, rect.centerY * ch)
                            drawCircle(color = Color(0xFFFFC107), radius = 11.dp.toPx(), center = center)
                            drawCircle(color = Color(0xFF5D4037), radius = 11.dp.toPx(), center = center, style = Stroke(width = 1.5.dp.toPx()))
                            drawCircle(color = Color(0xFF5D4037), radius = 3.5.dp.toPx(), center = center)
                        }
                    }
                }
            }
            for (block in searchBlocks) {
                val topLeft = Offset(block.bounds.left * cw, block.bounds.top * ch)
                val rectSize = Size(block.bounds.width * cw, block.bounds.height * ch)
                drawRect(color = Color(0xFFFFC107).copy(alpha = 0.30f), topLeft = topLeft, size = rectSize)
                drawRect(color = Color(0xFFFF8F00), topLeft = topLeft, size = rectSize, style = Stroke(width = 2.dp.toPx()))
            }
            for (box in ttsBoxes) {
                val topLeft = Offset(box.bounds.left * cw, box.bounds.top * ch)
                val rectSize = Size(box.bounds.width * cw, box.bounds.height * ch)
                drawRoundRect(
                    color = Color(0xFFFF9800).copy(alpha = 0.30f),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
                )
                drawRoundRect(
                    color = Color(0xFFEF6C00),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
            val s = dragStart
            val c = dragCurrent
            if (s != null && c != null) {
                val left = min(s.x, c.x)
                val top = min(s.y, c.y)
                val widthPx = abs(c.x - s.x)
                val heightPx = abs(c.y - s.y)
                drawRect(color = dragColor.copy(alpha = 0.35f), topLeft = Offset(left, top), size = Size(widthPx, heightPx))
                drawRect(color = dragColor, topLeft = Offset(left, top), size = Size(widthPx, heightPx), style = Stroke(width = 2.dp.toPx()))
            }
        }
        val gestureModifier = if (annotationMode) {
            Modifier.pointerInput(page, annotationColor, boxSize) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragStart = offset
                        dragCurrent = offset
                    },
                    onDrag = { change, amount ->
                        dragCurrent = (dragCurrent ?: change.position) + amount
                        change.consume()
                    },
                    onDragEnd = {
                        val s = dragStart
                        val c = dragCurrent
                        dragStart = null
                        dragCurrent = null
                        if (s != null && c != null && boxSize.width > 0 && boxSize.height > 0) {
                            val rect = PageRect(
                                min(s.x, c.x) / boxSize.width,
                                min(s.y, c.y) / boxSize.height,
                                max(s.x, c.x) / boxSize.width,
                                max(s.y, c.y) / boxSize.height,
                            ).clamp01()
                            if (rect.width > 0.015f && rect.height > 0.015f) {
                                onAddHighlight(rect)
                            } else {
                                onTap(rect.centerX, rect.centerY)
                            }
                        }
                    },
                    onDragCancel = {
                        dragStart = null
                        dragCurrent = null
                    },
                )
            }
        } else {
            Modifier.pointerInput(page, boxSize) {
                detectTapGestures(
                    onTap = { offset ->
                        if (boxSize.width > 0 && boxSize.height > 0) {
                            onTap((offset.x / boxSize.width).coerceIn(0f, 1f), (offset.y / boxSize.height).coerceIn(0f, 1f))
                        }
                    },
                    onDoubleTap = { onDoubleTap() },
                )
            }
        }
        Box(Modifier.matchParentSize().then(gestureModifier))
    }
}

@Composable
private fun TileImage(
    handle: PdfHandle,
    spec: TileSpec,
    tileController: TileRenderController,
    priority: Priority,
    tier: TileTier,
    colorFilter: ColorFilter?,
) {
    var bitmap by remember(spec.key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(spec.key, handle.uri) {
        val loaded = tileController.loadTile(handle, spec, priority, tier)
        bitmap = loaded?.asImageBitmap()
    }
    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            colorFilter = colorFilter,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

// -------------------------------------------------------------------- gestures

/**
 * Multi-touch pinch/pan (and optional single-finger pan when zoomed) for the viewer surfaces.
 *
 * The pointer input block is keyed only on Unit and reads the latest state through
 * [rememberUpdatedState], so crossing the zoomed threshold in the middle of a pinch never
 * restarts or cancels the gesture. The first few events of a pinch are consumed so the
 * underlying pager/tap detector does not react while two fingers are down.
 */
@Composable
private fun rememberZoomPanModifier(
    allowSingleFingerPan: Boolean,
    onGesture: (zoomFactor: Float, pan: Offset, centroid: Offset) -> Unit,
): Modifier {
    val currentAllowSingle = rememberUpdatedState(allowSingleFingerPan)
    val currentOnGesture = rememberUpdatedState(onGesture)
    return Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var multiTouch = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.count { it.pressed }
                if (pressed >= 2) {
                    multiTouch = true
                    val zoomChange = event.calculateZoom()
                    val pan = event.calculatePan()
                    val centroid = event.calculateCentroid(useCurrent = false)
                    if (zoomChange.isFinite() && zoomChange > 0f && centroid.x.isFinite() && centroid.y.isFinite() &&
                        (zoomChange != 1f || pan != Offset.Zero)
                    ) {
                        currentOnGesture.value(zoomChange, pan, centroid)
                        event.changes.forEach { if (it.pressed) it.consume() }
                    }
                } else if (pressed == 1 && (multiTouch || currentAllowSingle.value)) {
                    val pan = event.calculatePan()
                    val centroid = event.calculateCentroid(useCurrent = false)
                    if (pan != Offset.Zero && pan.x.isFinite() && pan.y.isFinite() && centroid.x.isFinite() && centroid.y.isFinite()) {
                        currentOnGesture.value(1f, pan, centroid)
                    }
                    if (multiTouch || pan != Offset.Zero) {
                        event.changes.forEach { if (it.pressed) it.consume() }
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

// -------------------------------------------------------------------- bottom bars

@Composable
private fun BlockActionBar(
    block: TextBlock,
    onRead: () -> Unit,
    onHighlight: (HighlightColor) -> Unit,
    onNote: () -> Unit,
    onBookmark: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(tonalElevation = 4.dp, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    block.text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close selection") }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onRead) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Read from here")
                }
                HighlightColor.entries.forEach { color ->
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(color.toColor())
                            .border(1.dp, Color.Black.copy(alpha = 0.2f), CircleShape)
                            .semantics { contentDescription = "Highlight ${color.label}" }
                            .clickable { onHighlight(color) },
                    )
                }
                TextButton(onClick = onNote) { Text("Note") }
                TextButton(onClick = onBookmark) { Text("Bookmark") }
            }
        }
    }
}

@Composable
private fun ViewerTtsBar(
    tts: TtsPlayerSnapshot,
    highlight: TtsHighlight?,
    currentPage: Int,
    onSeekToPage: () -> Unit,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onBookmark: () -> Unit,
    onOpenPlayer: () -> Unit,
    onDismissError: () -> Unit,
) {
    Surface(tonalElevation = 6.dp, shadowElevation = 10.dp, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            val error = tts.errorMessage
            if (tts.status == TtsPortStatus.ERROR && error != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f), maxLines = 3)
                    TextButton(onClick = onStop) { Text("Dismiss") }
                }
                return@Column
            }
            Text(
                tts.chunkText ?: if (tts.status == TtsPortStatus.PREPARING) "Preparing speech…" else "",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (highlight?.precise == true) FontWeight.Medium else FontWeight.Normal,
            )
            Spacer(Modifier.height(4.dp))
            val fraction = if (tts.durationMs > 0) (tts.positionMs.toFloat() / tts.durationMs).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                val status = when (tts.status) {
                    TtsPortStatus.PREPARING -> "Preparing"
                    TtsPortStatus.PLAYING -> "Playing"
                    TtsPortStatus.PAUSED -> "Paused"
                    TtsPortStatus.COMPLETED -> "Completed"
                    else -> "Idle"
                }
                val lang = tts.languageTag ?: ""
                val backend = if (tts.backend == TtsPortBackend.STREAMING_TTS) "streaming" else "buffered"
                Text(
                    "$status · $lang · $backend · ${tts.preparedAhead} ready",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onPrevious, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous chunk") }
                FilledIconButton(onClick = onToggle, modifier = Modifier.size(38.dp)) {
                    Icon(
                        if (tts.status == TtsPortStatus.PLAYING || tts.status == TtsPortStatus.PREPARING) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (tts.isPlaying) "Pause" else "Play",
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.SkipNext, contentDescription = "Next chunk") }
                IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.Stop, contentDescription = "Stop") }
                IconButton(onClick = onBookmark, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.BookmarkBorder, contentDescription = "Bookmark passage") }
                IconButton(onClick = onOpenPlayer, modifier = Modifier.size(36.dp)) { Icon(Icons.Filled.OpenInFull, contentDescription = "Open player") }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onSeekToPage,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .semantics { contentDescription = "Seek TTS to page ${currentPage + 1}" },
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Read page ${currentPage + 1}", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.weight(1f))
                tts.pageIndex?.let { page ->
                    Text(
                        "TTS · page ${page + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------------- sheets & dialogs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentSearchSheet(
    state: ViewerUiState,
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
            if (state.searchRunning) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
            if (!state.searchRunning && state.searchQuery.isNotBlank() && state.searchResults.isEmpty()) {
                Text(
                    "No matches found in this document. Pages without a text layer need OCR first; indexing continues in the background.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
                items(state.searchResults, key = { it.blockId + ":" + it.pageIndex + ":" + it.score }) { hit ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onOpenHit(hit) }.padding(vertical = 10.dp),
                    ) {
                        Text("Page ${hit.pageIndex + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(2.dp))
                        Text(snippetAnnotated(hit.snippet), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun snippetAnnotated(snippet: String): AnnotatedString {
    val segments: List<SnippetSegment> = SnippetParser.parse(snippet)
    return buildAnnotatedString {
        for (seg in segments) {
            if (seg.highlighted) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)) { append(seg.text) }
            } else {
                append(seg.text)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TocSheet(state: ViewerUiState, onJump: (Int) -> Unit, onBuild: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Table of contents", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (state.structureBuilding) {
                Text(
                    state.structureProgress?.let { "Analysing document structure… ${it.first}/${it.second} pages" } ?: "Analysing document structure…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
            if (state.sections.isEmpty() && !state.structureBuilding) {
                Text(
                    "No table of contents is available yet. Structure detection combines the PDF outline with heading, font and numbering heuristics.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Button(onClick = onBuild, modifier = Modifier.padding(bottom = 8.dp)) { Text("Build structure") }
            }
            LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                items(state.sections, key = { it.id }) { section ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onJump(section.startPage) }
                            .padding(start = ((section.level - 1).coerceIn(0, 5) * 18).dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                    ) {
                        Text(
                            section.title,
                            style = if (section.level <= 1) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (section.level <= 1) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val pages = if (section.startPage == section.endPage) "Page ${section.startPage + 1}" else "Pages ${section.startPage + 1}–${section.endPage + 1}"
                        Text(pages, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThumbnailsSheet(
    state: ViewerUiState,
    handle: PdfHandle,
    tileController: TileRenderController,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Text(
                "Pages",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().height(460.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gridItems(items = (0 until state.pageCount).toList(), key = { it }) { page ->
                    val aspect = state.aspectFor(page)
                    PageThumbnail(
                        page = page,
                        aspect = aspect,
                        handle = handle,
                        tileController = tileController,
                        selected = page == state.currentPage,
                        onClick = { onJump(page) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PageThumbnail(
    page: Int,
    aspect: Float,
    handle: PdfHandle,
    tileController: TileRenderController,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var bitmap by remember(page) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(page, handle.uri) {
        bitmap = tileController.loadPagePreview(handle, page, aspect, 220)?.asImageBitmap()
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick).padding(2.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = Color.White,
            border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, Color.Gray.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth().aspectRatio(1f / aspect.coerceIn(0.2f, 8f)),
        ) {
            val image = bitmap
            if (image != null) {
                Image(bitmap = image, contentDescription = "Page ${page + 1}", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text("${page + 1}", style = MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnnotationsSheet(
    state: ViewerUiState,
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
                Text(
                    "No annotations or bookmarks yet. Select a paragraph to highlight it or add a bookmark, or drag in annotation mode to mark a region.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                if (state.bookmarks.isNotEmpty()) {
                    item { MenuLabel("Bookmarks") }
                    items(state.bookmarks, key = { "bm-${it.id}" }) { bm ->
                        SheetRow(
                            title = bookmarkTitle(bm),
                            subtitle = buildString {
                                append("Page ${bm.pageIndex + 1}")
                                if (bm.kind == BookmarkKind.TTS_PASSAGE) append(" · audio passage")
                                else if (bm.kind == BookmarkKind.PASSAGE) append(" · passage")
                                bm.snippet?.let { append("\n").append(it.take(120)) }
                            },
                            onClick = { onJump(bm.pageIndex) },
                            onDelete = { onDeleteBookmark(bm.id) },
                        )
                    }
                }
                if (state.annotations.isNotEmpty()) {
                    item { MenuLabel("Annotations") }
                    items(state.annotations, key = { "an-${it.id}" }) { ann ->
                        SheetRow(
                            title = if (ann.type == AnnotationType.HIGHLIGHT) "${ann.color?.label ?: "Yellow"} highlight" else "Note",
                            subtitle = buildString {
                                append("Page ${ann.pageIndex + 1}")
                                val text = ann.note ?: ann.text
                                if (!text.isNullOrBlank()) append("\n").append(text.take(140))
                            },
                            onClick = { onJump(ann.pageIndex) },
                            onDelete = { onDeleteAnnotation(ann.id) },
                        )
                    }
                }
            }
        }
    }
}

private fun bookmarkTitle(bm: Bookmark): String = when (bm.kind) {
    BookmarkKind.PAGE -> bm.label.ifBlank { "Page ${bm.pageIndex + 1}" }
    BookmarkKind.PASSAGE -> "Passage: ${bm.label.take(60)}"
    BookmarkKind.TTS_PASSAGE -> "Audio: ${bm.label.take(60)}"
}

@Composable
private fun SheetRow(title: String, subtitle: String, onClick: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
    }
    HorizontalDivider()
}

@Composable
private fun NoteDialog(initialText: String, title: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Note") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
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
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { v -> value = v.filter { it.isDigit() }.take(6) },
                    label = { Text("Page number (1–$pageCount)") },
                    singleLine = true,
                )
                if (parsed != null && parsed !in 1..pageCount) {
                    Text("Enter a number between 1 and $pageCount", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onGo) }, enabled = parsed != null && parsed in 1..pageCount) { Text("Go") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
