package com.pdfreader.feature.library

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSource
import com.pdfreader.core.common.model.FolderGrant
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.LibrarySort
import com.pdfreader.core.designsystem.Badge
import com.pdfreader.core.designsystem.EmptyState
import com.pdfreader.core.designsystem.ErrorBanner
import com.pdfreader.core.designsystem.Formats
import com.pdfreader.core.designsystem.ProgressLine
import com.pdfreader.core.designsystem.SectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DocumentThumbnail(
    document: Document,
    loadThumbnail: suspend (Document) -> String?,
    modifier: Modifier = Modifier,
) {
    var path by remember(document.id, document.thumbnailPath) {
        mutableStateOf(document.thumbnailPath?.takeIf { it.isNotBlank() })
    }
    LaunchedEffect(document.id, document.accessible, document.lastModified) {
        if (path == null && document.accessible) {
            path = loadThumbnail(document)
        }
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            path?.let { p -> runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull() }
        }
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "Thumbnail of ${document.displayName}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    Icons.Outlined.PictureAsPdf,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

@Composable
fun DocumentRow(
    item: LibraryDocumentItem,
    loadThumbnail: suspend (Document) -> String?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    trailingMenu: (@Composable () -> Unit)? = null,
) {
    val doc = item.document
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DocumentThumbnail(doc, loadThumbnail, Modifier.width(48.dp).height(64.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                doc.displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (doc.accessible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(2.dp))
            val meta = buildString {
                append(Formats.bytes(doc.sizeBytes))
                append(" · ")
                append(Formats.date(doc.lastModified))
                doc.pageCount?.let { append(" · $it pages") }
            }
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val fraction = item.progressFraction
            if (fraction != null && item.progress != null) {
                Spacer(Modifier.height(5.dp))
                ProgressLine(fraction)
                Spacer(Modifier.height(3.dp))
                val total = doc.pageCount ?: 0
                val page = (item.progress.pageIndex + 1).coerceAtMost(total)
                Text(
                    if (item.isFinished) "Finished" else "Page $page of $total",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!doc.accessible || doc.indexingState == IndexingState.RUNNING) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!doc.accessible) Badge("Unavailable", container = MaterialTheme.colorScheme.errorContainer)
                    if (doc.indexingState == IndexingState.RUNNING) Badge("Indexing…")
                }
            }
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                if (doc.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = if (doc.isFavorite) "Remove from favourites" else "Add to favourites",
                tint = if (doc.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailingMenu?.invoke()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryRoute(
    onOpenDocument: (String) -> Unit,
    onOpenFolder: (Long, String) -> Unit,
    onOpenSearch: () -> Unit,
    onBrowseStorage: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) viewModel.addFolder(uri.toString())
    }
    LibraryScreen(
        state = state,
        loadThumbnail = viewModel::loadThumbnail,
        onAddFolder = { runCatching { launcher.launch(null) }.onFailure { viewModel.showMessage("No system folder picker is available.") } },
        onOpenDocument = { doc ->
            if (doc.accessible) {
                viewModel.openDocument(doc.id)
                onOpenDocument(doc.id)
            } else {
                viewModel.showMessage("This document is no longer accessible. Refresh the library or re-add its folder.")
            }
        },
        onOpenFolder = onOpenFolder,
        onOpenSearch = onOpenSearch,
        onBrowseStorage = onBrowseStorage,
        onToggleFavorite = viewModel::toggleFavorite,
        onSort = viewModel::setSort,
        onQueryChange = viewModel::onQueryChange,
        onRefresh = viewModel::refresh,
        onScanDevice = viewModel::scanDevicePdfs,
        onRemoveFolder = viewModel::removeFolder,
        onDismissMessage = viewModel::dismissMessage,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    loadThumbnail: suspend (Document) -> String?,
    onAddFolder: () -> Unit,
    onOpenDocument: (Document) -> Unit,
    onOpenFolder: (Long, String) -> Unit,
    onOpenSearch: () -> Unit,
    onBrowseStorage: () -> Unit,
    onToggleFavorite: (Document) -> Unit,
    onSort: (LibrarySort) -> Unit,
    onQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onScanDevice: () -> Unit,
    onRemoveFolder: (FolderGrant) -> Unit,
    onDismissMessage: () -> Unit,
) {
    var searchOpen by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var folderToRemove by remember { mutableStateOf<FolderGrant?>(null) }
    var folderMenuFor by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                title = {
                    if (searchOpen) {
                        TextField(
                            value = state.query,
                            onValueChange = onQueryChange,
                            placeholder = { Text("Filter by filename") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("PDF Reader", fontWeight = FontWeight.SemiBold)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) onQueryChange("")
                    }) {
                        Icon(if (searchOpen) Icons.Filled.Close else Icons.Filled.Search, contentDescription = if (searchOpen) "Close filename filter" else "Filter by filename")
                    }
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Outlined.ManageSearch, contentDescription = "Full-text search")
                    }
                    Box {
                        IconButton(onClick = { sortMenuOpen = true }) {
                            Icon(Icons.Filled.Tune, contentDescription = "Sort")
                        }
                        DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                            LibrarySort.entries.forEach { sort ->
                                DropdownMenuItem(
                                    text = { Text(if (sort == state.sort) "✓ ${sort.label}" else sort.label) },
                                    onClick = { onSort(sort); sortMenuOpen = false },
                                )
                            }
                        }
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh availability")
                    }
                    Box {
                        IconButton(onClick = { overflowOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Browse storage (SD card and folders)") },
                                leadingIcon = { Icon(Icons.Filled.SdStorage, contentDescription = null) },
                                onClick = { overflowOpen = false; onBrowseStorage() },
                            )
                            DropdownMenuItem(
                                text = { Text("Scan device PDFs (MediaStore)") },
                                leadingIcon = { Icon(Icons.Filled.Devices, contentDescription = null) },
                                onClick = { overflowOpen = false; onScanDevice() },
                            )
                            DropdownMenuItem(
                                text = { Text("Add folder…") },
                                leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                                onClick = { overflowOpen = false; onAddFolder() },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    state.message?.let { text ->
                        item(key = "message") {
                            ErrorBanner(message = text, onDismiss = onDismissMessage)
                        }
                    }
                    state.scanningFolderName?.let { name ->
                        item(key = "scanning") {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Text("Scanning $name…", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if (state.refreshing) {
                        item(key = "refreshing") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    }

                    if (state.folders.isEmpty() && state.totalDocuments == 0) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Filled.FolderOpen,
                                title = "Your library is empty",
                                message = "Browse your SD card and existing folders, or choose folders on this device, to discover PDFs. Files stay where they are; nothing is uploaded or copied.",
                                actionLabel = "Add folder",
                                onAction = onAddFolder,
                            )
                        }
                    }

                    item(key = "folders") {
                        SectionHeader(
                            title = "Folders",
                            trailing = {
                                TextButton(onClick = onAddFolder) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add folder")
                                }
                            },
                        )
                    }
                    item(key = "folder-row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "browse-storage") {
                                FolderActionCard(
                                    title = "Browse storage",
                                    subtitle = "SD card & folders",
                                    icon = Icons.Filled.SdStorage,
                                    onClick = onBrowseStorage,
                                )
                            }
                            items(state.folders, key = { "folder-${it.id}" }) { folder ->
                                FolderCard(
                                    folder = folder,
                                    onClick = { onOpenFolder(folder.id, "") },
                                    menuOpen = folderMenuFor == folder.id,
                                    onMenuToggle = { folderMenuFor = if (folderMenuFor == folder.id) null else folder.id },
                                    onRemove = { folderMenuFor = null; folderToRemove = folder },
                                )
                            }
                            item(key = "device-pdfs") {
                                FolderActionCard(
                                    title = "Device PDFs",
                                    subtitle = "MediaStore scan",
                                    icon = Icons.Filled.Devices,
                                    onClick = onScanDevice,
                                )
                            }
                        }
                    }

                    if (state.recent.isNotEmpty()) {
                        item(key = "recent-header") { SectionHeader("Continue reading") }
                        item(key = "recent-row") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(state.recent, key = { "recent-${it.document.id}" }) { item ->
                                    RecentCard(
                                        item = item,
                                        loadThumbnail = loadThumbnail,
                                        onClick = { onOpenDocument(item.document) },
                                    )
                                }
                            }
                        }
                    }

                    if (state.favorites.isNotEmpty()) {
                        item(key = "favorites-header") { SectionHeader("Favourites") }
                        items(state.favorites, key = { "fav-${it.document.id}" }) { item ->
                            DocumentRow(
                                item = item,
                                loadThumbnail = loadThumbnail,
                                onClick = { onOpenDocument(item.document) },
                                onToggleFavorite = { onToggleFavorite(item.document) },
                            )
                        }
                    }

                    if (state.totalDocuments > 0) {
                        item(key = "all-header") {
                            SectionHeader("All documents · ${state.allDocuments.size} of ${state.totalDocuments}")
                        }
                        if (state.allDocuments.isEmpty()) {
                            item(key = "no-match") {
                                Text(
                                    "No documents match \"${state.query}\".",
                                    modifier = Modifier.padding(16.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        items(state.allDocuments, key = { "doc-${it.document.id}" }) { item ->
                            DocumentRow(
                                item = item,
                                loadThumbnail = loadThumbnail,
                                onClick = { onOpenDocument(item.document) },
                                onToggleFavorite = { onToggleFavorite(item.document) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }

    folderToRemove?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToRemove = null },
            title = { Text("Remove folder?") },
            text = {
                Text("“${folder.displayName}” will be removed from the library. PDFs stay on the device, but reading progress, bookmarks and annotations stored for its documents are deleted from this app.")
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveFolder(folder)
                    folderToRemove = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { folderToRemove = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun FolderCard(
    folder: FolderGrant,
    onClick: () -> Unit,
    menuOpen: Boolean,
    onMenuToggle: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.width(190.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(
                    folder.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = onMenuToggle, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Folder options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuToggle) {
                        DropdownMenuItem(
                            text = { Text("Remove folder") },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                            onClick = onRemove,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!folder.accessible) {
                Badge("Permission lost", container = MaterialTheme.colorScheme.errorContainer)
                Spacer(Modifier.height(4.dp))
            }
            Text(
                if (folder.accessible) "Tap to browse" else "Tap to browse (unavailable)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Open folder",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onClick),
            )
        }
    }
}

@Composable
private fun FolderActionCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        modifier = Modifier.width(150.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecentCard(item: LibraryDocumentItem, loadThumbnail: suspend (Document) -> String?, onClick: () -> Unit) {
    val doc = item.document
    Column(
        modifier = Modifier.width(118.dp).clickable(onClick = onClick),
    ) {
        DocumentThumbnail(doc, loadThumbnail, Modifier.fillMaxWidth().height(156.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(6.dp))
        Text(
            doc.title ?: doc.displayName,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val fraction = item.progressFraction
        if (fraction != null) {
            Spacer(Modifier.height(4.dp))
            ProgressLine(fraction)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderRoute(
    folderId: Long,
    onBack: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenFolder: (Long, String) -> Unit,
    viewModel: FolderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FolderScreen(
        state = state,
        loadThumbnail = viewModel::loadThumbnail,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onOpenFolder = { path -> onOpenFolder(folderId, path) },
        onOpenDocument = { doc ->
            if (doc.accessible) {
                viewModel.openDocument(doc.id)
                onOpenDocument(doc.id)
            }
        },
        onDismissError = viewModel::dismissError,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    state: FolderUiState,
    loadThumbnail: suspend (Document) -> String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenDocument: (Document) -> Unit,
    onDismissError: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.breadcrumbs.lastOrNull()?.name ?: "Folder",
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
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Rescan folder")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.breadcrumbs.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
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
                        TextButton(onClick = { if (!isCurrent) onOpenFolder(crumb.path) }) {
                            Text(crumb.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                HorizontalDivider()
            }
            if (state.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorBanner(message = it, onDismiss = onDismissError, onRetry = onRefresh) }
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.items.isEmpty() && state.error == null -> EmptyState(
                    icon = Icons.Filled.FolderOpen,
                    title = "Nothing here",
                    message = "This folder contains no PDFs or subfolders. Use refresh to scan again.",
                    actionLabel = "Rescan",
                    onAction = onRefresh,
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(state.items.filter { it.isDirectory }, key = { "dir-${it.uri}" }) { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onOpenFolder(entry.name) }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(14.dp))
                            Text(entry.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(state.items.filter { !it.isDirectory && it.document != null }, key = { "pdf-${it.uri}" }) { entry ->
                        val doc = entry.document ?: return@items
                        DocumentRow(
                            item = LibraryDocumentItem(doc, entry.progress),
                            loadThumbnail = loadThumbnail,
                            onClick = { onOpenDocument(doc) },
                            onToggleFavorite = {},
                        )
                    }
                }
            }
        }
    }
}
