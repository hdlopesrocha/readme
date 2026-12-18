package com.pdfreader.feature.tts.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdfreader.core.common.model.TtsBackendType
import com.pdfreader.core.designsystem.Badge
import com.pdfreader.core.designsystem.EmptyState
import com.pdfreader.core.designsystem.ErrorBanner
import com.pdfreader.core.designsystem.Formats
import com.pdfreader.core.designsystem.SectionHeader
import com.pdfreader.feature.tts.TtsError
import com.pdfreader.feature.tts.TtsPlaybackStatus
import com.pdfreader.feature.tts.TtsUiState
import java.util.Locale

@Composable
fun AudioRoute(
    onOpenPlayer: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: TtsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AudioScreen(
        state = state,
        onPlayDocument = viewModel::play,
        onOpenPlayer = onOpenPlayer,
        onOpenDocument = onOpenDocument,
        onOpenSettings = onOpenSettings,
        onTogglePlayPause = viewModel::togglePlayPause,
        onStop = viewModel::stop,
        onPreviousChunk = viewModel::previousChunk,
        onNextChunk = viewModel::nextChunk,
        onBookmark = viewModel::bookmarkCurrentPassage,
        onDismissError = viewModel::clearError,
        onRefreshEngine = viewModel::refreshEngine,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioScreen(
    state: AudioUiState,
    onPlayDocument: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onPreviousChunk: () -> Unit,
    onNextChunk: () -> Unit,
    onBookmark: () -> Unit,
    onDismissError: () -> Unit,
    onRefreshEngine: () -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Audio", fontWeight = FontWeight.SemiBold) }) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            val p = state.playback
            if (p.documentId != null && (p.isActive || p.status == TtsPlaybackStatus.ERROR || p.status == TtsPlaybackStatus.COMPLETED)) {
                item(key = "now-playing") {
                    SectionHeader("Now playing", trailing = {
                        TextButton(onClick = onOpenPlayer) {
                            Icon(Icons.Filled.OpenInFull, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Player")
                        }
                    })
                }
                item(key = "now-playing-card") {
                    NowPlayingCard(
                        playback = p,
                        onTogglePlayPause = onTogglePlayPause,
                        onStop = onStop,
                        onPreviousChunk = onPreviousChunk,
                        onNextChunk = onNextChunk,
                        onBookmark = onBookmark,
                        onOpenSettings = onOpenSettings,
                        onDismissError = onDismissError,
                        bookmarkSaved = state.bookmarkSaved,
                    )
                }
            } else {
                item(key = "idle-intro") {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("Listen to your PDFs", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                "Speech is generated incrementally while you read: Portuguese uses European Portuguese voices (pt-PT) and English uses US or UK voices. Choose a document below or tap a paragraph in the viewer and select “Read from here”.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }

            if (state.engineAvailable == false || state.voiceCount == 0) {
                item(key = "engine-warning") {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                if (state.engineAvailable == false) "No text-to-speech engine is available on this device."
                                else "The TTS engine is installed but reports no voices.",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "Install or configure a speech engine and voices in the system settings. Voices are never replaced by voices from another language or region.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onOpenSettings) { Text("Voice settings") }
                                TextButton(onClick = onRefreshEngine) { Text("Check again") }
                            }
                        }
                    }
                }
            }

            item(key = "recent-header") { SectionHeader("Recently opened documents") }
            if (state.items.isEmpty() && !state.loading) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Outlined.PictureAsPdf,
                        title = "Nothing to read yet",
                        message = "Open a PDF from the Library. Recent documents appear here and can be started with one tap.",
                    )
                }
            }
            items(state.items, key = { "audio-doc-${it.document.id}" }) { item ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenDocument(item.document.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.document.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val subtitle = when {
                            item.ttsProgress != null -> "Last spoken: ${item.ttsProgress.snippet?.take(70) ?: "page ${item.ttsProgress.pageIndex + 1}"}"
                            item.readingPage != null -> "Last read page: ${item.readingPage + 1}"
                            else -> "Not started yet"
                        }
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!item.document.accessible) Badge("Unavailable", container = MaterialTheme.colorScheme.errorContainer)
                    }
                    FilledIconButton(onClick = { onPlayDocument(item.document.id) }, enabled = item.document.accessible) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Read ${item.document.displayName} aloud")
                    }
                }
            }
        }
    }
}

@Composable
fun PlaybackErrorBanner(error: TtsError, onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Playback problem", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            }
            Text(error.message, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (error.language != null) TextButton(onClick = onOpenSettings) { Text("Open voice settings") }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

@Composable
fun PlaybackProgress(playback: TtsUiState, modifier: Modifier = Modifier) {
    val fraction = if (playback.durationMs > 0) (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f) else 0f
    Column(modifier) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val statusLabel = when (playback.status) {
                TtsPlaybackStatus.PREPARING -> "Preparing speech…"
                TtsPlaybackStatus.PLAYING -> "Playing"
                TtsPlaybackStatus.PAUSED -> "Paused"
                TtsPlaybackStatus.COMPLETED -> "Completed"
                TtsPlaybackStatus.ERROR -> "Stopped with an error"
                TtsPlaybackStatus.IDLE -> "Idle"
            }
            val backendLabel = if (playback.backend == TtsBackendType.STREAMING_TTS) "Streaming" else "Buffered"
            Text("$statusLabel · ${Formats.duration(playback.positionMs)} / ${Formats.duration(playback.durationMs)} · $backendLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val lang = playback.language?.tag?.let { tag ->
                val gender = when (playback.voiceGender) {
                    com.pdfreader.core.common.model.VoiceGender.MALE -> "male"
                    com.pdfreader.core.common.model.VoiceGender.FEMALE -> "female"
                    else -> "unspecified"
                }
                "$tag · $gender"
            }
            if (lang != null) Text(lang, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun NowPlayingCard(
    playback: TtsUiState,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onPreviousChunk: () -> Unit,
    onNextChunk: () -> Unit,
    onBookmark: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissError: () -> Unit,
    bookmarkSaved: Boolean,
    modifier: Modifier = Modifier,
    onOpenPlayer: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(playback.documentTitle ?: "Document", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            playback.error?.let { error ->
                PlaybackErrorBanner(error = error, onOpenSettings = onOpenSettings, onDismiss = onDismissError)
            }
            Text(
                playback.currentChunk?.displayText ?: if (playback.status == TtsPlaybackStatus.PREPARING) "Preparing the first chunk…" else "",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            PlaybackProgress(playback)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPreviousChunk) { Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous chunk") }
                FilledIconButton(onClick = onTogglePlayPause, modifier = Modifier.size(52.dp)) {
                    Icon(
                        if (playback.status == TtsPlaybackStatus.PLAYING || playback.status == TtsPlaybackStatus.PREPARING) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                    )
                }
                IconButton(onClick = onNextChunk) { Icon(Icons.Filled.SkipNext, contentDescription = "Next chunk") }
                IconButton(onClick = onStop) { Icon(Icons.Filled.Stop, contentDescription = "Stop") }
                IconButton(onClick = onBookmark) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = "Bookmark this passage", tint = if (bookmarkSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (onOpenPlayer != null) {
                    IconButton(onClick = onOpenPlayer) { Icon(Icons.Filled.OpenInFull, contentDescription = "Open player") }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Speed ${String.format(Locale.US, "%.2f", playback.speed)}×", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${playback.preparedAhead} chunk(s) ready ahead", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun PlayerRoute(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: TtsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    PlayerScreen(
        state = state,
        onBack = onBack,
        onOpenSettings = onOpenSettings,
        onTogglePlayPause = viewModel::togglePlayPause,
        onStop = viewModel::stop,
        onPreviousChunk = viewModel::previousChunk,
        onNextChunk = viewModel::nextChunk,
        onPreviousParagraph = viewModel::previousParagraph,
        onNextParagraph = viewModel::nextParagraph,
        onPreviousSection = viewModel::previousSection,
        onNextSection = viewModel::nextSection,
        onSeekBack = { viewModel.seekBy(-10_000) },
        onSeekForward = { viewModel.seekBy(10_000) },
        onSetSpeed = viewModel::setSpeed,
        onSetSleepTimer = viewModel::setSleepTimer,
        onBookmark = viewModel::bookmarkCurrentPassage,
        onDismissError = viewModel::clearError,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: AudioUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onPreviousChunk: () -> Unit,
    onNextChunk: () -> Unit,
    onPreviousParagraph: () -> Unit,
    onNextParagraph: () -> Unit,
    onPreviousSection: () -> Unit,
    onNextSection: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onBookmark: () -> Unit,
    onDismissError: () -> Unit,
) {
    val p = state.playback
    var sleepMenuOpen by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Now playing", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = onBookmark) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = "Bookmark passage", tint = if (state.bookmarkSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            )
        },
    ) { padding ->
        if (p.documentId == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Filled.GraphicEq,
                    title = "Nothing is playing",
                    message = "Start reading aloud from the Audio tab or from a paragraph in the viewer.",
                )
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            Text(p.documentTitle ?: "Document", style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                buildString {
                    append("Chunk ${p.currentChunk?.ordinal?.plus(1) ?: 0}")
                    p.currentChunk?.let { append(" · page ${it.pageIndex + 1}") }
                    p.language?.let { append(" · ${it.tag}") }
                    p.voiceName?.let { append(" · ${it.substringBeforeLast('-').take(24)}") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            p.error?.let { error -> PlaybackErrorBanner(error, onOpenSettings, onDismissError) }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    p.currentChunk?.displayText ?: if (p.status == TtsPlaybackStatus.PREPARING) "Preparing the first chunk…" else "No text",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(16.dp),
                )
            }
            PlaybackProgress(p)
            // Transport controls
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPreviousSection) { Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous section", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = onPreviousParagraph) { Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous paragraph") }
                FilledIconButton(onClick = onTogglePlayPause, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (p.status == TtsPlaybackStatus.PLAYING || p.status == TtsPlaybackStatus.PREPARING) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (p.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(32.dp),
                    )
                }
                IconButton(onClick = onNextParagraph) { Icon(Icons.Filled.SkipNext, contentDescription = "Next paragraph") }
                IconButton(onClick = onNextSection) { Icon(Icons.Filled.SkipNext, contentDescription = "Next section", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSeekBack) { Text("−10 s") }
                IconButton(onClick = onPreviousChunk) { Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous chunk") }
                IconButton(onClick = onStop) { Icon(Icons.Filled.Stop, contentDescription = "Stop") }
                IconButton(onClick = onNextChunk) { Icon(Icons.Filled.SkipNext, contentDescription = "Next chunk") }
                TextButton(onClick = onSeekForward) { Text("+10 s") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.clickable { showSpeedDialog = true }) {
                    Text("Speed ${String.format(Locale.US, "%.2f", p.speed)}×", modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                }
                Box {
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.clickable { sleepMenuOpen = true }) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Bedtime, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            val endsAt = p.sleepTimerEndsAt
                            Text(
                                if (endsAt != null) {
                                    val remaining = ((endsAt - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0)
                                    "Sleep in ${remaining + 1} min"
                                } else {
                                    "Sleep timer"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    DropdownMenu(expanded = sleepMenuOpen, onDismissRequest = { sleepMenuOpen = false }) {
                        listOf(0 to "Off", 5 to "5 minutes", 15 to "15 minutes", 30 to "30 minutes", 60 to "60 minutes").forEach { (minutes, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { sleepMenuOpen = false; onSetSleepTimer(minutes) })
                        }
                    }
                }
            }
            Text(
                "Text and audio stay in sync at sentence level (exact word ranges when the engine reports them). Bookmarking the current passage stores the position so you can resume audio from the Bookmarks tab.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showSpeedDialog) {
        var speed by remember { mutableStateOf(p.speed) }
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback speed") },
            text = {
                Column {
                    Text(String.format(Locale.US, "%.2f×", speed), style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = speed,
                        onValueChange = { speed = it },
                        valueRange = 0.5f..2.5f,
                        steps = 7,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { preset ->
                            FilterChip(selected = speed == preset, onClick = { speed = preset }, label = { Text("${preset}×") })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSetSpeed(speed); showSpeedDialog = false }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Cancel") } },
        )
    }
}
