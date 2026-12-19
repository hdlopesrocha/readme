package com.pdfreader.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.FolderGrant
import com.pdfreader.core.common.model.LibrarySort
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.port.BackgroundWorkScheduler
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.FolderGrantRepository
import com.pdfreader.core.common.repository.PreferencesRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.filesystem.SafFileSystem
import com.pdfreader.feature.library.data.OfflineDocumentRepository
import com.pdfreader.feature.library.data.ThumbnailGenerator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class LibraryUiState(
    val loading: Boolean = true,
    val folders: List<FolderGrant> = emptyList(),
    val recent: List<LibraryDocumentItem> = emptyList(),
    val favorites: List<LibraryDocumentItem> = emptyList(),
    val allDocuments: List<LibraryDocumentItem> = emptyList(),
    val totalDocuments: Int = 0,
    val sort: LibrarySort = LibrarySort.MODIFIED_DESC,
    val query: String = "",
    val scanningFolderName: String? = null,
    val refreshing: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val documentRepository: DocumentRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val folderGrantRepository: FolderGrantRepository,
    private val preferencesRepository: PreferencesRepository,
    private val offlineRepository: OfflineDocumentRepository,
    private val thumbnailGenerator: ThumbnailGenerator,
    private val scheduler: BackgroundWorkScheduler,
) : ViewModel() {

    suspend fun loadThumbnail(document: Document): String? = thumbnailGenerator.ensureThumbnail(document)

    fun showMessage(text: String) {
        message.value = text
    }

    private data class CoreData(
        val folders: List<FolderGrant>,
        val documents: List<Document>,
        val progress: Map<String, ReadingProgress>,
        val sort: LibrarySort,
    )

    private data class Dynamic(
        val query: String,
        val scanningFolderName: String?,
        val refreshing: Boolean,
        val message: String?,
    )

    private val query = MutableStateFlow("")
    private val scanning = MutableStateFlow<Pair<Long, String>?>(null)
    private val refreshing = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    private val core = combine(
        folderGrantRepository.observeFolders(),
        documentRepository.observeAllDocuments(),
        readingProgressRepository.observeAllProgress(),
        preferencesRepository.preferences,
    ) { folders, docs, progress, prefs ->
        CoreData(folders, docs, progress.associateBy { it.documentId }, prefs.defaultSort)
    }

    private val dynamic = combine(query, scanning, refreshing, message) { q, scan, ref, msg ->
        Dynamic(q, scan?.second, ref, msg)
    }

    val state: StateFlow<LibraryUiState> = combine(core, dynamic) { c, d ->
        val favourites = c.documents.filter { it.isFavorite }
        LibraryUiState(
            loading = false,
            folders = c.folders,
            recent = LibraryFilter.recentItems(c.documents, c.progress),
            favorites = LibraryFilter.favoriteItems(favourites, c.progress),
            allDocuments = LibraryFilter.libraryItems(c.documents, c.progress, d.query, c.sort),
            totalDocuments = c.documents.size,
            sort = c.sort,
            query = d.query,
            scanningFolderName = d.scanningFolderName,
            refreshing = d.refreshing,
            message = d.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun setSort(sort: LibrarySort) {
        viewModelScope.launch { preferencesRepository.setDefaultSort(sort) }
    }

    fun dismissMessage() {
        message.value = null
    }

    fun addFolder(treeUri: String) {
        viewModelScope.launch {
            var folderName = "Folder"
            try {
                val outcome = offlineRepository.addFolder(treeUri)
                folderName = outcome.displayName
                scanning.value = outcome.folderId to outcome.displayName
                val result = offlineRepository.scanFolder(outcome.folderId)
                message.value = if (result.inaccessible) {
                    "The selected folder is not accessible."
                } else {
                    "Scanned $folderName: ${result.discovered} PDFs (${result.added} new, ${result.changed} changed)."
                }
                if (result.discovered > 0) {
                    scheduler.scheduleThumbnails()
                    scheduler.scheduleIndexing()
                }
            } catch (e: Throwable) {
                message.value = "Could not add folder: ${e.message ?: "unknown error"}"
            } finally {
                scanning.value = null
            }
        }
    }

    fun removeFolder(folder: FolderGrant) {
        viewModelScope.launch {
            try {
                offlineRepository.removeFolder(folder)
                message.value = "Removed ${folder.displayName} and its library entries."
            } catch (e: Throwable) {
                message.value = "Could not remove folder: ${e.message}"
            }
        }
    }

    fun toggleFavorite(document: Document) {
        viewModelScope.launch {
            runCatching { documentRepository.setFavorite(document.id, !document.isFavorite) }
                .onFailure { message.value = "Could not update favourites: ${it.message}" }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            try {
                val changes = withContext(Dispatchers.IO) { offlineRepository.refreshAccessibility() }
                message.value = if (changes > 0) "Updated availability of $changes document(s)." else "Library is up to date."
            } catch (e: Throwable) {
                message.value = "Refresh failed: ${e.message}"
            } finally {
                refreshing.value = false
            }
        }
    }

    fun scanDevicePdfs() {
        viewModelScope.launch {
            refreshing.value = true
            try {
                val count = withContext(Dispatchers.IO) { offlineRepository.refreshMediaStore() }
                message.value = if (count > 0) {
                    "Found $count PDFs through MediaStore."
                } else {
                    "No additional PDFs are exposed through MediaStore on this device. Use Browse storage or folders for full access."
                }
                if (count > 0) scheduler.scheduleThumbnails()
            } catch (e: Throwable) {
                message.value = "MediaStore scan failed: ${e.message}"
            } finally {
                refreshing.value = false
            }
        }
    }

    fun openDocument(documentId: String) {
        viewModelScope.launch {
            runCatching { documentRepository.markOpened(documentId) }
        }
    }
}

data class FolderCrumb(val name: String, val path: String)

data class FolderListItem(
    val name: String,
    val uri: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val document: Document?,
    val progress: ReadingProgress?,
)

data class FolderUiState(
    val folderId: Long = -1,
    val path: String = "",
    val grantName: String = "",
    val breadcrumbs: List<FolderCrumb> = emptyList(),
    val items: List<FolderListItem> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val refreshing: Boolean = false,
)

@HiltViewModel
class FolderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val documentRepository: DocumentRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val folderGrantRepository: FolderGrantRepository,
    private val saf: SafFileSystem,
    private val offlineRepository: OfflineDocumentRepository,
    private val thumbnailGenerator: ThumbnailGenerator,
) : ViewModel() {

    suspend fun loadThumbnail(document: Document): String? = thumbnailGenerator.ensureThumbnail(document)

    val folderId: Long = savedStateHandle.get<Long>("folderId") ?: -1L
    val path: String = savedStateHandle.get<String>("folderPath")?.let { Uri.decode(it) }.orEmpty()

    private sealed interface Listing {
        data object Loading : Listing
        data class Loaded(val grantName: String, val entries: List<RawEntry>) : Listing
        data class Error(val message: String) : Listing
    }

    private data class RawEntry(
        val name: String,
        val uri: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val lastModified: Long,
        val document: Document?,
    )

    private val listing = MutableStateFlow<Listing>(Listing.Loading)
    private val refreshing = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)

    init {
        loadListing()
    }

    val state: StateFlow<FolderUiState> = combine(
        listing,
        documentRepository.observeDocumentsInFolder(folderId),
        readingProgressRepository.observeAllProgress(),
        refreshing,
        errorMessage,
    ) { list, docs, progress, ref, err ->
        val docsById = docs.associateBy { it.id }
        val progressById = progress.associateBy { it.documentId }
        when (list) {
            Listing.Loading -> FolderUiState(folderId, path, loading = true, refreshing = ref, error = err)
            is Listing.Error -> FolderUiState(folderId, path, loading = false, error = err ?: list.message, refreshing = ref)
            is Listing.Loaded -> {
                val items = list.entries.map { raw ->
                    val doc = raw.document?.let { docsById[it.id] ?: it }
                    FolderListItem(
                        name = raw.name,
                        uri = raw.uri,
                        isDirectory = raw.isDirectory,
                        sizeBytes = doc?.sizeBytes ?: raw.sizeBytes,
                        lastModified = doc?.lastModified ?: raw.lastModified,
                        document = doc,
                        progress = doc?.let { progressById[it.id] },
                    )
                }
                FolderUiState(
                    folderId = folderId,
                    path = path,
                    grantName = list.grantName,
                    breadcrumbs = buildCrumbs(list.grantName, path),
                    items = items,
                    loading = false,
                    error = err,
                    refreshing = ref,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FolderUiState(folderId, path))

    private fun loadListing() {
        viewModelScope.launch {
            if (folderId <= 0) {
                listing.value = Listing.Error("Folder not found")
                return@launch
            }
            val grant = folderGrantRepository.getFolder(folderId)
            if (grant == null) {
                listing.value = Listing.Error("This folder is no longer in the library.")
                return@launch
            }
            if (!saf.hasPersistedPermission(grant.treeUri)) {
                listing.value = Listing.Error("Permission to access this folder was revoked. Remove the folder and add it again.")
                return@launch
            }
            try {
                val children = withContext(Dispatchers.IO) { saf.listChildren(Uri.parse(grant.treeUri), path) }
                val entries = ArrayList<RawEntry>()
                for (child in children) {
                    if (child.isDirectory) {
                        entries.add(RawEntry(child.name, child.uri.toString(), true, 0, 0, null))
                    } else if (child.isPdf) {
                        val relative = if (path.isEmpty()) child.name else "$path/${child.name}"
                        val doc = runCatching {
                            offlineRepository.ensureDocument(child.uri.toString(), folderId, relative, child.name)
                        }.getOrNull()
                        if (doc != null) {
                            entries.add(RawEntry(child.name, child.uri.toString(), false, child.sizeBytes, child.lastModified, doc))
                        }
                    }
                }
                listing.value = Listing.Loaded(grant.displayName, entries)
            } catch (e: Throwable) {
                listing.value = Listing.Error("Could not read folder: ${e.message}")
            }
        }
    }

    fun openDocument(documentId: String) {
        viewModelScope.launch { runCatching { documentRepository.markOpened(documentId) } }
    }

    fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            errorMessage.value = null
            try {
                val outcome = withContext(Dispatchers.IO) { offlineRepository.scanFolder(folderId) }
                if (outcome.inaccessible) errorMessage.value = "This folder is not accessible."
                loadListing()
            } catch (e: Throwable) {
                errorMessage.value = "Scan failed: ${e.message}"
            } finally {
                refreshing.value = false
            }
        }
    }

    fun dismissError() {
        errorMessage.value = null
    }

    companion object {
        private fun buildCrumbs(grantName: String, path: String): List<FolderCrumb> {
            val crumbs = ArrayList<FolderCrumb>()
            crumbs.add(FolderCrumb(grantName.ifBlank { "Folder" }, ""))
            if (path.isNotBlank()) {
                val segments = path.split('/').filter { it.isNotBlank() }
                var current = ""
                for (segment in segments) {
                    current = if (current.isEmpty()) segment else "$current/$segment"
                    crumbs.add(FolderCrumb(segment, current))
                }
            }
            return crumbs
        }
    }
}
