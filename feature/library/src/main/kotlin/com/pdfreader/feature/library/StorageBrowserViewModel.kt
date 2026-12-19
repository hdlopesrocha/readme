package com.pdfreader.feature.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdfreader.core.common.port.BackgroundWorkScheduler
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.FolderGrantRepository
import com.pdfreader.core.filesystem.SafFileSystem
import com.pdfreader.feature.library.data.OfflineDocumentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class StorageVolumeUi(
    val label: String,
    val path: String,
    val removable: Boolean,
    val primary: Boolean,
)

data class StorageEntryUi(
    val name: String,
    val path: String,
    val uri: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
)

data class StorageCrumb(val label: String, val path: String)

data class StorageBrowserUiState(
    val hasAccess: Boolean = false,
    val requiresRuntimePermission: Boolean = true,
    val path: String = "",
    val volumeRootPath: String = "",
    val title: String = "Browse storage",
    val volumes: List<StorageVolumeUi> = emptyList(),
    val items: List<StorageEntryUi> = emptyList(),
    val breadcrumbs: List<StorageCrumb> = emptyList(),
    val loading: Boolean = true,
    val addingFolder: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/**
 * Browses existing folders on mounted storage volumes (internal shared storage and removable
 * SD cards) using direct filesystem access, and can add any browsed folder as a library grant
 * (a file:// tree). SAF folder grants remain available as the no-broad-permission fallback.
 */
@HiltViewModel
class StorageBrowserViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val saf: SafFileSystem,
    private val offlineRepository: OfflineDocumentRepository,
    private val documentRepository: DocumentRepository,
    private val folderGrantRepository: FolderGrantRepository,
    private val scheduler: BackgroundWorkScheduler,
) : ViewModel() {

    val path: String = savedStateHandle.get<String>("storagePath")?.let { Uri.decode(it) }.orEmpty()

    private val _state = MutableStateFlow(
        StorageBrowserUiState(
            path = path,
            requiresRuntimePermission = saf.requiresRuntimeStoragePermission(),
        ),
    )
    val state: StateFlow<StorageBrowserUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val snapshot = withContext(Dispatchers.IO) { loadSnapshot() }
            _state.update { current ->
                snapshot.copy(
                    addingFolder = current.addingFolder,
                    message = current.message,
                )
            }
        }
    }

    private fun loadSnapshot(): StorageBrowserUiState {
        val runtimePermission = saf.requiresRuntimeStoragePermission()
        val hasAccess = saf.hasAllFilesAccess()
        if (!hasAccess) {
            return StorageBrowserUiState(
                hasAccess = false,
                requiresRuntimePermission = runtimePermission,
                path = path,
                loading = false,
            )
        }
        val volumes = saf.storageVolumes().map {
            StorageVolumeUi(
                label = it.label,
                path = it.path,
                removable = it.removable,
                primary = it.primary,
            )
        }
        if (path.isBlank()) {
            return StorageBrowserUiState(
                hasAccess = true,
                requiresRuntimePermission = runtimePermission,
                path = "",
                title = "Browse storage",
                volumes = volumes,
                loading = false,
            )
        }
        val canonicalTarget = runCatching { File(path).canonicalPath }.getOrDefault(path)
        val volume = volumes
            .filter { canonicalTarget == it.path || canonicalTarget.startsWith(it.path + File.separator) }
            .maxByOrNull { it.path.length }
            ?: return StorageBrowserUiState(
                hasAccess = true,
                requiresRuntimePermission = runtimePermission,
                path = path,
                title = "Browse storage",
                volumes = volumes,
                loading = false,
                error = "This folder is not on a readable storage volume.",
            )
        val entries = saf.listStorageDirectory(path)
            .filter { it.isDirectory || it.isPdf }
            .map { entry ->
                StorageEntryUi(
                    name = entry.name,
                    path = entry.uri.path ?: entry.name,
                    uri = entry.uri.toString(),
                    isDirectory = entry.isDirectory,
                    sizeBytes = entry.sizeBytes,
                    lastModified = entry.lastModified,
                )
            }
        val crumbs = buildBreadcrumbs(volume, canonicalTarget)
        val exists = runCatching { File(path).exists() }.getOrDefault(false)
        return StorageBrowserUiState(
            hasAccess = true,
            requiresRuntimePermission = runtimePermission,
            path = path,
            volumeRootPath = volume.path,
            title = crumbs.lastOrNull()?.label ?: "Browse storage",
            volumes = volumes,
            items = entries,
            breadcrumbs = crumbs,
            loading = false,
            error = if (exists) null else "This folder is no longer available.",
        )
    }

    private fun buildBreadcrumbs(volume: StorageVolumeUi, canonicalTarget: String): List<StorageCrumb> {
        val crumbs = ArrayList<StorageCrumb>()
        crumbs.add(StorageCrumb(volume.label, volume.path))
        val relative = canonicalTarget.removePrefix(volume.path).trimStart(File.separatorChar)
        if (relative.isNotBlank()) {
            var current = volume.path
            for (segment in relative.split(File.separatorChar).filter { it.isNotBlank() }) {
                current = File(current, segment).path
                crumbs.add(StorageCrumb(segment, current))
            }
        }
        return crumbs
    }

    fun allFilesAccessIntents() = saf.allFilesAccessIntents()

    fun onRuntimePermissionResult(granted: Boolean) {
        if (granted) {
            refresh()
        } else {
            _state.update {
                it.copy(error = "Storage permission was denied. You can still add individual folders with the system picker.")
            }
        }
    }

    fun onAccessSettingsUnavailable() {
        _state.update {
            it.copy(error = "Could not open the file-access settings screen. Open Settings → Apps → PDF Reader → Permissions to allow file access.")
        }
    }

    fun onPickerUnavailable() {
        _state.update { it.copy(error = "No system folder picker is available.") }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun openEntry(entry: StorageEntryUi, onOpened: (String) -> Unit) {
        viewModelScope.launch {
            if (!saf.isAccessible(entry.uri)) {
                _state.update { it.copy(error = "This file is no longer accessible.") }
                return@launch
            }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val doc = offlineRepository.ensureDocument(entry.uri, null, entry.path, entry.name)
                    documentRepository.markOpened(doc.id)
                    doc
                }
            }
            result.onSuccess { doc ->
                scheduler.scheduleThumbnails()
                scheduler.scheduleIndexing(doc.id)
                onOpened(doc.id)
            }
                .onFailure { error ->
                    _state.update {
                        it.copy(error = "Could not open ${entry.name}: ${error.message ?: "unknown error"}")
                    }
                }
        }
    }

    /** Adds a folder from a browsed absolute path (file:// tree grant). */
    fun addFolder(pathToAdd: String) {
        if (pathToAdd.isBlank()) return
        addTreeUri(Uri.fromFile(File(pathToAdd)).toString())
    }

    /** Adds a folder from the system picker (SAF tree grant). */
    fun addSafFolder(treeUri: String) {
        addTreeUri(treeUri)
    }

    private fun addTreeUri(treeUri: String) {
        if (_state.value.addingFolder) return
        viewModelScope.launch {
            _state.update { it.copy(addingFolder = true, error = null, message = null) }
            try {
                val result = withContext(Dispatchers.IO) {
                    val existing = folderGrantRepository.getFolders().firstOrNull { it.treeUri == treeUri }
                    val folderId: Long
                    val displayName: String
                    val alreadyPresent: Boolean
                    if (existing != null) {
                        folderId = existing.id
                        displayName = existing.displayName
                        alreadyPresent = true
                    } else {
                        val added = offlineRepository.addFolder(treeUri)
                        folderId = added.folderId
                        displayName = added.displayName
                        alreadyPresent = false
                    }
                    val outcome = offlineRepository.scanFolder(folderId)
                    Triple(outcome, displayName, alreadyPresent)
                }
                val outcome = result.first
                val displayName = result.second
                val alreadyPresent = result.third
                val text = if (outcome.inaccessible) {
                    "The selected folder is not accessible."
                } else {
                    val verb = if (alreadyPresent) "Rescanned" else "Added"
                    "$verb $displayName: ${outcome.discovered} PDFs (${outcome.added} new, ${outcome.changed} changed)."
                }
                if (outcome.discovered > 0) {
                    scheduler.scheduleThumbnails()
                    scheduler.scheduleIndexing()
                }
                _state.update { it.copy(addingFolder = false, message = text) }
            } catch (e: Throwable) {
                _state.update {
                    it.copy(addingFolder = false, error = "Could not add folder: ${e.message ?: "unknown error"}")
                }
            }
        }
    }
}
