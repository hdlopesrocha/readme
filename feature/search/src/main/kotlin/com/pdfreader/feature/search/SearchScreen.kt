package com.pdfreader.feature.search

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.SearchHistoryEntry
import com.pdfreader.core.common.model.SearchHit
import com.pdfreader.core.common.model.SearchRequest
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.SearchRepository
import com.pdfreader.core.common.text.SnippetParser
import com.pdfreader.core.designsystem.Badge
import com.pdfreader.core.designsystem.EmptyState
import com.pdfreader.core.designsystem.ErrorBanner
import com.pdfreader.core.designsystem.Formats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GlobalSearchResult(val document: Document?, val hit: SearchHit)

data class OpenSearchTarget(val documentId: String, val pageIndex: Int, val query: String)

data class SearchUiState(
    val query: String = "",
    val phraseMode: Boolean = false,
    val results: List<GlobalSearchResult> = emptyList(),
    val history: List<SearchHistoryEntry> = emptyList(),
    val loading: Boolean = false,
    val hasSearched: Boolean = false,
    val ftsAvailable: Boolean? = null,
    val error: String? = null,
)

@HiltViewModel
class GlobalSearchViewModel @Inject constructor(
    private val searchRepository: SearchRepository,
    private val documentRepository: DocumentRepository,
) : ViewModel() {

    private data class Core(
        val query: String,
        val phraseMode: Boolean,
        val results: List<GlobalSearchResult>,
        val loading: Boolean,
        val hasSearched: Boolean,
    )

    private val query = MutableStateFlow("")
    private val phraseMode = MutableStateFlow(false)
    private val results = MutableStateFlow<List<GlobalSearchResult>>(emptyList())
    private val loading = MutableStateFlow(false)
    private val hasSearched = MutableStateFlow(false)
    private val ftsAvailable = MutableStateFlow<Boolean?>(null)
    private val error = MutableStateFlow<String?>(null)
    private var searchJob: Job? = null

    private val _openTarget = MutableSharedFlow<OpenSearchTarget>(extraBufferCapacity = 2)
    val openTarget: SharedFlow<OpenSearchTarget> = _openTarget.asSharedFlow()

    private val core = combine(query, phraseMode, results, loading, hasSearched) { q, p, r, l, h -> Core(q, p, r, l, h) }

    val state: StateFlow<SearchUiState> = combine(core, searchRepository.observeHistory(), ftsAvailable, error) { c, history, fts, err ->
        SearchUiState(
            query = c.query,
            phraseMode = c.phraseMode,
            results = c.results,
            history = history,
            loading = c.loading,
            hasSearched = c.hasSearched,
            ftsAvailable = fts,
            error = err,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    init {
        viewModelScope.launch { ftsAvailable.value = runCatching { searchRepository.isFtsAvailable() }.getOrNull() }
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun setPhraseMode(enabled: Boolean) {
        phraseMode.value = enabled
        if (query.value.isNotBlank()) search()
    }

    fun search() {
        val q = query.value.trim()
        if (q.isEmpty()) {
            results.value = emptyList()
            hasSearched.value = false
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            loading.value = true
            error.value = null
            try {
                val hits = searchRepository.search(SearchRequest(q, phrase = phraseMode.value, limit = 80))
                val docs = documentRepository.getDocuments(hits.map { it.documentId }.distinct()).associateBy { it.id }
                results.value = hits.map { GlobalSearchResult(docs[it.documentId], it) }
                hasSearched.value = true
                runCatching { searchRepository.addHistory(q) }
            } catch (e: Throwable) {
                error.value = "Search failed: ${e.message}"
            } finally {
                loading.value = false
            }
        }
    }

    fun useHistory(text: String) {
        query.value = text
        search()
    }

    fun clearHistory() {
        viewModelScope.launch { runCatching { searchRepository.clearHistory() } }
    }

    fun openResult(result: GlobalSearchResult) {
        _openTarget.tryEmit(OpenSearchTarget(result.hit.documentId, result.hit.pageIndex, query.value.trim()))
    }

    fun clearQuery() {
        query.value = ""
        results.value = emptyList()
        hasSearched.value = false
    }

    fun dismissError() {
        error.value = null
    }
}

@Composable
fun SearchRoute(
    onBack: () -> Unit,
    onOpenDocument: (documentId: String, pageIndex: Int, query: String) -> Unit,
    viewModel: GlobalSearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.openTarget.collect { target -> onOpenDocument(target.documentId, target.pageIndex, target.query) }
    }
    SearchScreen(
        state = state,
        onBack = onBack,
        onQueryChange = viewModel::onQueryChange,
        onSearch = viewModel::search,
        onPhraseModeChange = viewModel::setPhraseMode,
        onUseHistory = viewModel::useHistory,
        onClearHistory = viewModel::clearHistory,
        onOpenResult = viewModel::openResult,
        onClearQuery = viewModel::clearQuery,
        onDismissError = viewModel::dismissError,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPhraseModeChange: (Boolean) -> Unit,
    onUseHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onOpenResult: (GlobalSearchResult) -> Unit,
    onClearQuery: () -> Unit,
    onDismissError: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                title = { Text("Search library", fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Search text in all documents") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = onClearQuery) { Icon(Icons.Filled.Close, contentDescription = "Clear query") }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        onSearch()
                    }),
                )
                TextButton(onClick = onSearch) { Text("Search") }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.phraseMode,
                    onClick = { onPhraseModeChange(!state.phraseMode) },
                    label = { Text("Exact phrase") },
                )
                if (state.ftsAvailable == false) Badge("Basic matching (FTS5 unavailable)")
                Spacer(Modifier.weight(1f))
                if (state.ftsAvailable == true) Badge("Full-text index (FTS5)")
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorBanner(message = it, onDismiss = onDismissError) }
            Box(Modifier.fillMaxSize()) {
                when {
                    !state.hasSearched && !state.loading -> {
                        if (state.history.isEmpty()) {
                            EmptyState(
                                icon = Icons.Outlined.ManageSearch,
                                title = "Search inside your PDFs",
                                message = "Type a word or phrase to search across every indexed document, including recognised OCR text. Matching is case- and accent-insensitive. Documents are indexed in the background as they are opened.",
                            )
                        } else {
                            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                                item(key = "history-header") {
                                    Row(
                                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Recent searches", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        TextButton(onClick = onClearHistory) {
                                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Clear")
                                        }
                                    }
                                }
                                items(state.history, key = { it.query }) { entry ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable { onUseHistory(entry.query) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Filled.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(12.dp))
                                        Text(entry.query, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("×${entry.useCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    state.hasSearched && state.results.isEmpty() && !state.loading -> {
                        EmptyState(
                            icon = Icons.Outlined.ManageSearch,
                            title = "No matches found",
                            message = "Nothing in the indexed text matches \"${state.query}\". Documents that have not been indexed yet, or scanned pages awaiting OCR, are not searchable until processing finishes.",
                            actionLabel = "Clear",
                            onAction = onClearQuery,
                        )
                    }
                    else -> {
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            item(key = "result-count") {
                                Text(
                                    "${state.results.size} result(s)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                            items(state.results, key = { it.hit.blockId + it.hit.pageIndex + it.hit.documentId }) { result ->
                                SearchResultRow(result, onClick = { onOpenResult(result) })
                            }
                        }
                    }
                }
                if (state.loading && !state.hasSearched) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(result: GlobalSearchResult, onClick: () -> Unit) {
    val doc = result.document
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    doc?.title ?: doc?.displayName ?: "Document",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Badge("Page ${result.hit.pageIndex + 1}")
            }
            if (doc != null && !doc.accessible) {
                Spacer(Modifier.height(2.dp))
                Badge("Unavailable", container = MaterialTheme.colorScheme.errorContainer)
            }
            Spacer(Modifier.height(6.dp))
            Text(highlightedSnippet(result.hit.snippet), style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (doc != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "${Formats.bytes(doc.sizeBytes)} · ${Formats.date(doc.lastModified)}" + (doc.lastOpenedAt?.let { " · opened ${Formats.date(it)}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun highlightedSnippet(snippet: String): AnnotatedString {
    val segments = SnippetParser.parse(snippet)
    val highlightColor = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        for (seg in segments) {
            if (seg.highlighted) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlightColor)) { append(seg.text) }
            } else {
                append(seg.text)
            }
        }
    }
}
