package com.pdfreader.feature.bookmarks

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.model.Bookmark
import com.pdfreader.core.common.model.BookmarkKind
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.port.TtsPlaybackPort
import com.pdfreader.core.common.repository.BookmarkRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.designsystem.EmptyState
import com.pdfreader.core.designsystem.SectionHeader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class BookmarkFilter(val label: String) { ALL("All"), PAGES("Pages"), PASSAGES("Passages"), AUDIO("Audio") }

data class BookmarkItem(val bookmark: Bookmark, val document: Document?)

data class BookmarkGroup(val documentId: String, val documentTitle: String, val items: List<BookmarkItem>)

data class BookmarksUiState(
    val filter: BookmarkFilter = BookmarkFilter.ALL,
    val groups: List<BookmarkGroup> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = true,
)

@HiltViewModel
class BookmarksViewModel @Inject constructor(
    private val bookmarkRepository: BookmarkRepository,
    private val documentRepository: DocumentRepository,
    private val tts: TtsPlaybackPort,
) : ViewModel() {

    private val filter = MutableStateFlow(BookmarkFilter.ALL)

    val state: StateFlow<BookmarksUiState> = combine(
        bookmarkRepository.observeAll(),
        documentRepository.observeAllDocuments(),
        filter,
    ) { bookmarks, documents, selectedFilter ->
        val docs = documents.associateBy { it.id }
        val filtered = bookmarks.filter { bm ->
            when (selectedFilter) {
                BookmarkFilter.ALL -> true
                BookmarkFilter.PAGES -> bm.kind == BookmarkKind.PAGE
                BookmarkFilter.PASSAGES -> bm.kind == BookmarkKind.PASSAGE || bm.kind == BookmarkKind.TTS_PASSAGE
                BookmarkFilter.AUDIO -> bm.kind == BookmarkKind.TTS_PASSAGE
            }
        }
        val groups = filtered
            .groupBy { it.documentId }
            .map { (docId, items) ->
                val doc = docs[docId]
                BookmarkGroup(
                    documentId = docId,
                    documentTitle = doc?.title ?: doc?.displayName ?: "Document",
                    items = items.sortedWith(compareBy({ it.pageIndex }, { it.createdAt })).map { BookmarkItem(it, doc) },
                )
            }
            .sortedBy { it.documentTitle.lowercase() }
        BookmarksUiState(filter = selectedFilter, groups = groups, total = filtered.size, loading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookmarksUiState())

    fun setFilter(value: BookmarkFilter) {
        filter.value = value
    }

    fun delete(id: String) {
        viewModelScope.launch { runCatching { bookmarkRepository.delete(id) } }
    }

    /** Resumes audio from a passage / TTS bookmark, or starts reading from a page bookmark. */
    fun resumeAudio(bookmark: Bookmark) {
        val blockId = bookmark.blockId
        if (blockId != null) {
            tts.playFromBlock(bookmark.documentId, bookmark.pageIndex, blockId)
        } else {
            tts.play(bookmark.documentId, bookmark.pageIndex)
        }
    }

    fun stopAudio() = tts.stop()
}

@Composable
fun BookmarksRoute(
    onOpenDocument: (documentId: String, pageIndex: Int) -> Unit,
    viewModel: BookmarksViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    BookmarksScreen(
        state = state,
        onFilter = viewModel::setFilter,
        onOpenDocument = onOpenDocument,
        onDelete = viewModel::delete,
        onResumeAudio = viewModel::resumeAudio,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    state: BookmarksUiState,
    onFilter: (BookmarkFilter) -> Unit,
    onOpenDocument: (documentId: String, pageIndex: Int) -> Unit,
    onDelete: (String) -> Unit,
    onResumeAudio: (Bookmark) -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Bookmarks", fontWeight = FontWeight.SemiBold) }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookmarkFilter.entries.forEach { f ->
                    FilterChip(selected = state.filter == f, onClick = { onFilter(f) }, label = { Text(f.label) })
                }
            }
            Box(Modifier.fillMaxSize()) {
                if (state.groups.isEmpty() && !state.loading) {
                    EmptyState(
                        icon = Icons.Outlined.Bookmarks,
                        title = "No bookmarks yet",
                        message = "Bookmark pages from the viewer toolbar, bookmark a paragraph from the selection bar, or save the current spoken passage from the player. Audio bookmarks resume speech from the exact bookmarked position.",
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        for (group in state.groups) {
                            item(key = "group-${group.documentId}") {
                                SectionHeader("${group.documentTitle} · ${group.items.size}")
                            }
                            items(group.items, key = { it.bookmark.id }) { item ->
                                BookmarkRow(
                                    item = item,
                                    onOpen = { onOpenDocument(item.bookmark.documentId, item.bookmark.pageIndex) },
                                    onDelete = { onDelete(item.bookmark.id) },
                                    onResumeAudio = { onResumeAudio(item.bookmark) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarkRow(item: BookmarkItem, onOpen: () -> Unit, onDelete: () -> Unit, onResumeAudio: () -> Unit) {
    val bm = item.bookmark
    val icon = when (bm.kind) {
        BookmarkKind.PAGE -> Icons.Filled.Bookmark
        BookmarkKind.PASSAGE -> Icons.Filled.FormatQuote
        BookmarkKind.TTS_PASSAGE -> Icons.AutoMirrored.Filled.VolumeUp
    }
    val kindLabel = when (bm.kind) {
        BookmarkKind.PAGE -> "Page bookmark"
        BookmarkKind.PASSAGE -> "Passage bookmark"
        BookmarkKind.TTS_PASSAGE -> "Audio passage"
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    bm.label.ifBlank { "Page ${bm.pageIndex + 1}" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "$kindLabel · page ${bm.pageIndex + 1}" + (if (bm.kind != BookmarkKind.PAGE) (bm.snippet?.let { " · ${it.take(90)}" } ?: "") else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.document != null && !item.document.accessible) {
                    Spacer(Modifier.height(2.dp))
                    Text("Document unavailable", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (bm.kind != BookmarkKind.PAGE) {
                FilledTonalIconButton(onClick = onResumeAudio, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Resume audio from this bookmark")
                }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete bookmark") }
        }
    }
}
