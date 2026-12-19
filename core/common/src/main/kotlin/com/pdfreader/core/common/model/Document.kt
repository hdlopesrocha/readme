package com.pdfreader.core.common.model

enum class IndexingState { NONE, QUEUED, RUNNING, INDEXED, FAILED }

enum class DocumentSource { SAF_TREE, MEDIA_STORE, FILESYSTEM }

/** Cheap descriptor used to detect external modification of a PDF. */
data class DocumentVersion(
    val sizeBytes: Long,
    val lastModified: Long,
    val fingerprint: String? = null,
) {
    fun isSameAs(other: DocumentVersion?): Boolean {
        if (other == null) return false
        if (fingerprint != null && other.fingerprint != null) return fingerprint == other.fingerprint
        return sizeBytes == other.sizeBytes && lastModified == other.lastModified
    }
}

data class Document(
    val id: String,
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val folderId: Long?,
    val relativePath: String,
    val title: String? = null,
    val author: String? = null,
    val pageCount: Int? = null,
    val thumbnailPath: String? = null,
    val isFavorite: Boolean = false,
    val addedAt: Long = 0L,
    val lastOpenedAt: Long? = null,
    val fingerprint: String? = null,
    val indexingState: IndexingState = IndexingState.NONE,
    val accessible: Boolean = true,
    val textLayerAvailable: Boolean? = null,
    val structureAt: Long? = null,
    val lastIndexedAt: Long? = null,
    val source: DocumentSource = DocumentSource.SAF_TREE,
) {
    val version: DocumentVersion get() = DocumentVersion(sizeBytes, lastModified, fingerprint)
    val hasStructure: Boolean get() = structureAt != null
}

data class FolderGrant(
    val id: Long,
    val treeUri: String,
    val displayName: String,
    val addedAt: Long,
    val lastVerifiedAt: Long? = null,
    val accessible: Boolean = true,
)

data class ReadingProgress(
    val documentId: String,
    val pageIndex: Int,
    val pageProgress: Float = 0f,
    val blockId: String? = null,
    val updatedAt: Long = 0L,
)

enum class LibrarySort(val label: String) {
    NAME_ASC("Name A–Z"),
    NAME_DESC("Name Z–A"),
    MODIFIED_DESC("Recently modified"),
    SIZE_DESC("Largest first"),
}

/** A PDF discovered during a folder scan, before it is merged into persisted documents. */
data class DiscoveredPdf(
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val relativePath: String,
    val folderId: Long?,
    val source: DocumentSource,
)
