package com.pdfreader.feature.library

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdfreader.core.designsystem.EmptyState
import com.pdfreader.core.designsystem.ErrorBanner
import com.pdfreader.core.designsystem.Formats
import com.pdfreader.core.designsystem.SectionHeader

@Composable
fun StorageBrowserRoute(
    path: String,
    onBack: () -> Unit,
    onOpenPath: (String) -> Unit,
    onOpenDocument: (String) -> Unit,
    viewModel: StorageBrowserViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val safFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.addSafFolder(uri.toString())
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onRuntimePermissionResult(granted)
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.refresh()
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    StorageBrowserScreen(
        state = state,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onOpenPath = onOpenPath,
        onOpenEntry = { entry ->
            if (entry.isDirectory) {
                onOpenPath(entry.path)
            } else {
                viewModel.openEntry(entry, onOpenDocument)
            }
        },
        onRequestAccess = {
            if (state.requiresRuntimePermission) {
                permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            } else {
                var launched = false
                for (intent in viewModel.allFilesAccessIntents()) {
                    if (runCatching { settingsLauncher.launch(intent) }.isSuccess) {
                        launched = true
                        break
                    }
                }
                if (!launched) viewModel.onAccessSettingsUnavailable()
            }
        },
        onAddFolderViaPicker = {
            runCatching { safFolderLauncher.launch(null) }.onFailure { viewModel.onPickerUnavailable() }
        },
        onAddPath = viewModel::addFolder,
        onDismissError = viewModel::dismissError,
        onDismissMessage = viewModel::dismissMessage,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageBrowserScreen(
    state: StorageBrowserUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenPath: (String) -> Unit,
    onOpenEntry: (StorageEntryUi) -> Unit,
    onRequestAccess: () -> Unit,
    onAddFolderViaPicker: () -> Unit,
    onAddPath: (String) -> Unit,
    onDismissError: () -> Unit,
    onDismissMessage: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.hasAccess) {
                        if (state.path.isNotBlank()) {
                            IconButton(
                                onClick = { onAddPath(state.path) },
                                enabled = !state.addingFolder,
                            ) {
                                Icon(Icons.Filled.LibraryAdd, contentDescription = "Add this folder to the library")
                            }
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh storage")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!state.hasAccess) {
                StorageAccessPanel(
                    requiresRuntimePermission = state.requiresRuntimePermission,
                    onRequestAccess = onRequestAccess,
                    onAddFolderViaPicker = onAddFolderViaPicker,
                )
                return@Column
            }
            state.message?.let { text ->
                ErrorBanner(message = text, onDismiss = onDismissMessage)
            }
            state.error?.let { text ->
                ErrorBanner(message = text, onDismiss = onDismissError, onRetry = onRefresh)
            }
            if (state.addingFolder) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("Adding folder to library…", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (state.loading && state.volumes.isEmpty() && state.items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }
            if (state.path.isBlank()) {
                StorageVolumesContent(state, onOpenPath, onAddPath, onRefresh)
            } else {
                StorageFolderContent(state, onOpenPath, onOpenEntry, onRefresh)
            }
        }
    }
}

@Composable
private fun StorageAccessPanel(
    requiresRuntimePermission: Boolean,
    onRequestAccess: () -> Unit,
    onAddFolderViaPicker: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.SdStorage,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Explore existing folders",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (requiresRuntimePermission) {
                "Allow PDF Reader to read files on this device and SD card so you can browse existing folders. PDFs are read in place and never uploaded."
            } else {
                "Android hides existing folders on the SD card and shared storage unless PDF Reader has “All files access”. Allow it to browse existing folders on internal storage and SD cards directly. PDFs are read in place and never uploaded."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        Button(onClick = onRequestAccess) {
            Text(if (requiresRuntimePermission) "Allow storage access" else "Allow file access")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onAddFolderViaPicker) {
            Text("Use system folder picker")
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "The system picker can add individual folders without broad access, but Android 11+ does not allow selecting the SD card root or Download root with it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StorageVolumesContent(
    state: StorageBrowserUiState,
    onOpenPath: (String) -> Unit,
    onAddPath: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    if (state.volumes.isEmpty()) {
        EmptyState(
            icon = Icons.Filled.SdStorage,
            title = "No storage volumes found",
            message = "No mounted shared storage or SD card was found. Insert or mount the card and tap refresh, or add a folder with the system picker.",
            actionLabel = "Refresh",
            onAction = onRefresh,
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "volumes-header") { SectionHeader("Storage volumes") }
        items(state.volumes, key = { it.path }) { volume ->
            StorageVolumeRow(
                volume = volume,
                enabled = !state.addingFolder,
                onOpen = { onOpenPath(volume.path) },
                onAdd = { onAddPath(volume.path) },
            )
        }
        item(key = "volumes-note") {
            Text(
                "Tap a volume to explore existing folders. Use the add button to scan a whole volume or folder into your library. PDFs are read in place and never copied or uploaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun StorageVolumeRow(
    volume: StorageVolumeUi,
    enabled: Boolean,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (volume.removable) Icons.Filled.SdStorage else Icons.Filled.Storage,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                volume.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                volume.path,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onAdd, enabled = enabled) {
            Icon(
                Icons.Filled.LibraryAdd,
                contentDescription = "Add ${volume.label} to library",
            )
        }
    }
}

@Composable
private fun StorageFolderContent(
    state: StorageBrowserUiState,
    onOpenPath: (String) -> Unit,
    onOpenEntry: (StorageEntryUi) -> Unit,
    onRefresh: () -> Unit,
) {
    if (state.breadcrumbs.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            state.breadcrumbs.forEachIndexed { index, crumb ->
                if (index > 0) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                val isCurrent = index == state.breadcrumbs.lastIndex
                TextButton(onClick = { if (!isCurrent) onOpenPath(crumb.path) }) {
                    Text(
                        crumb.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
        HorizontalDivider()
    }
    if (state.items.isEmpty()) {
        EmptyState(
            icon = Icons.Filled.FolderOpen,
            title = "No folders or PDFs here",
            message = "This folder contains no subfolders or PDF files. Some system folders, such as Android/data, are restricted by Android.",
            actionLabel = "Rescan",
            onAction = onRefresh,
        )
        return
    }
    val directories = state.items.filter { it.isDirectory }
    val documents = state.items.filter { !it.isDirectory }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(directories, key = { "dir-${it.path}" }) { entry ->
            StorageDirectoryRow(entry, onOpenPath)
        }
        items(documents, key = { "pdf-${it.path}" }) { entry ->
            StoragePdfRow(entry, onOpenEntry)
        }
    }
}

@Composable
private fun StorageDirectoryRow(entry: StorageEntryUi, onOpenPath: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenPath(entry.path) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Text(
            entry.name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StoragePdfRow(entry: StorageEntryUi, onOpenEntry: (StorageEntryUi) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenEntry(entry) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.PictureAsPdf,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${Formats.bytes(entry.sizeBytes)} · ${Formats.date(entry.lastModified)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
