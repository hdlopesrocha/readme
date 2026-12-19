package com.pdfreader.feature.library.data

import android.content.Context
import android.net.Uri
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.model.DocumentSource
import com.pdfreader.core.common.model.FolderGrant
import com.pdfreader.core.common.model.IndexingState
import com.pdfreader.core.common.model.ReadingProgress
import com.pdfreader.core.common.port.AppException
import com.pdfreader.core.common.port.ThumbnailStore
import com.pdfreader.core.common.repository.DocumentContentRepository
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.common.repository.FolderGrantRepository
import com.pdfreader.core.common.repository.ReadingProgressRepository
import com.pdfreader.core.common.repository.TtsProgressRepository
import com.pdfreader.core.filesystem.SafFileSystem
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import com.pdfreader.core.pdfengine.tiles.PdfTileCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Folder grants, recursive scanning, MediaStore discovery, accessibility verification and
 * document-change invalidation. Access is granted per folder through the Storage Access
 * Framework, or through the optional direct filesystem browser (file:// tree grants backed by
 * the storage-access permission); documents are read in place and never imported into
 * private storage.
 */
@Singleton
class OfflineDocumentRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val documentRepository: DocumentRepository,
    private val folderGrantRepository: FolderGrantRepository,
    private val contentRepository: DocumentContentRepository,
    private val readingProgressRepository: ReadingProgressRepository,
    private val ttsProgressRepository: TtsProgressRepository,
    private val saf: SafFileSystem,
    private val thumbnails: ThumbnailStore,
    private val tileCache: PdfTileCache,
    private val sessionManager: PdfSessionManager,
) {
    data class FolderAddOutcome(val folderId: Long, val displayName: String)

    data class ScanOutcome(
        val discovered: Int,
        val added: Int,
        val changed: Int,
        val missing: Int,
        val inaccessible: Boolean,
    )

    /** Persists the tree permission and registers a folder grant. Throws AppException on failure. */
    suspend fun addFolder(treeUri: String): FolderAddOutcome {
        val uri = Uri.parse(treeUri)
        saf.persistTreePermission(uri)
        val name = saf.displayNameForTree(uri)
        val folderId = folderGrantRepository.addFolder(treeUri, name)
        return FolderAddOutcome(folderId, name)
    }

    /** Removes the grant, releases its persisted permission and deletes its documents. */
    suspend fun removeFolder(folder: FolderGrant) {
        val documents = documentRepository.getDocumentsInFolder(folder.id)
        documents.forEach {
            sessionManager.closeDocument(it.id)
            tileCache.clearDocument(it.id)
            thumbnails.delete(it.id)
        }
        folderGrantRepository.removeFolder(folder.id)
        saf.releaseTreePermission(folder.treeUri)
    }

    /**
     * Recursively scans a granted folder. New PDFs are added, metadata of known PDFs is
     * refreshed, documents missing from the tree are marked inaccessible and documents whose
     * size or modification time changed have all derived data invalidated.
     */
    suspend fun scanFolder(folderId: Long, onProgress: (Int) -> Unit = {}): ScanOutcome {
        val grant = folderGrantRepository.getFolder(folderId)
            ?: return ScanOutcome(0, 0, 0, 0, inaccessible = true)
        val treeUri = Uri.parse(grant.treeUri)
        val existingDocs = documentRepository.getDocumentsInFolder(folderId)
        if (!saf.hasPersistedPermission(grant.treeUri)) {
            folderGrantRepository.markFolderVerified(folderId, false)
            val inaccessible = existingDocs.filter { it.accessible }
            if (inaccessible.isNotEmpty()) {
                documentRepository.upsertDocuments(inaccessible.map { it.copy(accessible = false) })
            }
            return ScanOutcome(0, 0, 0, inaccessible.size, inaccessible = true)
        }
        val existingByUri = existingDocs.associateBy { it.uri }
        val seen = HashSet<String>()
        var added = 0
        var changed = 0
        val summary = saf.scanPdfs(treeUri, folderId) { batch ->
            val now = System.currentTimeMillis()
            val upserts = ArrayList<Document>()
            for (d in batch) {
                seen.add(d.uri)
                val id = SafFileSystem.documentIdForUri(d.uri)
                val prev = existingByUri[d.uri]
                if (prev == null) {
                    val fingerprint = runCatching { saf.computeFingerprint(d.uri, d.sizeBytes, d.lastModified) }.getOrNull()
                    upserts.add(
                        Document(
                            id = id,
                            uri = d.uri,
                            displayName = d.displayName,
                            sizeBytes = d.sizeBytes,
                            lastModified = d.lastModified,
                            folderId = folderId,
                            relativePath = d.relativePath,
                            addedAt = now,
                            fingerprint = fingerprint,
                            accessible = true,
                            source = d.source,
                        ),
                    )
                    added++
                } else {
                    val versionChanged = prev.sizeBytes != d.sizeBytes || prev.lastModified != d.lastModified
                    if (versionChanged) {
                        changed++
                        invalidateDerived(prev, resetProgress = true)
                        val fingerprint = runCatching { saf.computeFingerprint(d.uri, d.sizeBytes, d.lastModified) }.getOrNull()
                        upserts.add(
                            prev.copy(
                                displayName = d.displayName,
                                sizeBytes = d.sizeBytes,
                                lastModified = d.lastModified,
                                relativePath = d.relativePath,
                                folderId = folderId,
                                accessible = true,
                                fingerprint = fingerprint,
                                thumbnailPath = null,
                                pageCount = null,
                                structureAt = null,
                                lastIndexedAt = null,
                                indexingState = IndexingState.NONE,
                                textLayerAvailable = null,
                            ),
                        )
                    } else if (prev.displayName != d.displayName || prev.relativePath != d.relativePath ||
                        !prev.accessible || prev.folderId != folderId
                    ) {
                        upserts.add(
                            prev.copy(
                                displayName = d.displayName,
                                relativePath = d.relativePath,
                                folderId = folderId,
                                accessible = true,
                            ),
                        )
                    }
                }
            }
            if (upserts.isNotEmpty()) documentRepository.upsertDocuments(upserts)
            onProgress(seen.size)
        }
        val missing = existingDocs.filter { it.uri !in seen && it.accessible }
        if (missing.isNotEmpty()) {
            documentRepository.upsertDocuments(missing.map { it.copy(accessible = false) })
        }
        folderGrantRepository.markFolderVerified(folderId, !summary.inaccessible)
        return ScanOutcome(summary.discovered, added, changed, missing.size, summary.inaccessible)
    }

    /** Ensures a document row exists for a PDF URI found while browsing a folder. */
    suspend fun ensureDocument(
        uri: String,
        folderId: Long?,
        relativePath: String,
        displayName: String,
    ): Document {
        val id = SafFileSystem.documentIdForUri(uri)
        documentRepository.getDocument(id)?.let { existing ->
            if (!existing.accessible) {
                val updated = existing.copy(accessible = true)
                documentRepository.updateDocument(updated)
                return updated
            }
            return existing
        }
        val meta = saf.queryMeta(uri)
        val now = System.currentTimeMillis()
        val inferredSource = if (Uri.parse(uri).scheme == "file") {
            DocumentSource.FILESYSTEM
        } else {
            DocumentSource.SAF_TREE
        }
        val doc = Document(
            id = id,
            uri = uri,
            displayName = displayName,
            sizeBytes = meta?.sizeBytes ?: 0L,
            lastModified = meta?.lastModified ?: 0L,
            folderId = folderId,
            relativePath = relativePath,
            addedAt = now,
            accessible = meta?.exists != false,
            source = inferredSource,
        )
        documentRepository.upsertDocuments(listOf(doc))
        return doc
    }

    /**
     * Verifies folder permissions and the accessibility of every known document. Called on
     * pull-to-refresh and after returning to the library.
     */
    suspend fun refreshAccessibility(): Int {
        val grants = folderGrantRepository.getFolders()
        val grantAccessible = HashMap<Long, Boolean>()
        for (grant in grants) {
            val ok = saf.hasPersistedPermission(grant.treeUri) &&
                saf.isTreeAccessible(Uri.parse(grant.treeUri))
            grantAccessible[grant.id] = ok
            folderGrantRepository.markFolderVerified(grant.id, ok)
        }
        val docs = documentRepository.observeAllDocuments().first()
        val updates = ArrayList<Document>()
        for (doc in docs) {
            val folderOk = doc.folderId?.let { grantAccessible[it] } ?: true
            val accessible = folderOk && (if (folderOk) saf.isAccessible(doc.uri) else false)
            if (accessible != doc.accessible) updates.add(doc.copy(accessible = accessible))
        }
        if (updates.isNotEmpty()) documentRepository.upsertDocuments(updates)
        return updates.size
    }

    /** Best-effort discovery of PDFs exposed through MediaStore. */
    suspend fun refreshMediaStore(): Int {
        val found = saf.discoverMediaStorePdfs()
        if (found.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val existing = documentRepository.observeAllDocuments().first()
            .filter { it.source == DocumentSource.MEDIA_STORE }
            .associateBy { it.uri }
        val upserts = found.map { d ->
            val prev = existing[d.uri]
            if (prev != null) {
                prev.copy(displayName = d.displayName, sizeBytes = d.sizeBytes, lastModified = d.lastModified, accessible = true)
            } else {
                Document(
                    id = SafFileSystem.documentIdForUri(d.uri),
                    uri = d.uri,
                    displayName = d.displayName,
                    sizeBytes = d.sizeBytes,
                    lastModified = d.lastModified,
                    folderId = null,
                    relativePath = d.relativePath,
                    addedAt = now,
                    accessible = true,
                    source = DocumentSource.MEDIA_STORE,
                )
            }
        }
        documentRepository.upsertDocuments(upserts)
        val foundUris = found.map { it.uri }.toSet()
        val stale = existing.values.filter { it.uri !in foundUris && it.accessible }
        if (stale.isNotEmpty()) documentRepository.upsertDocuments(stale.map { it.copy(accessible = false) })
        return upserts.size
    }

    /** Invalidates derived data of a document after its bytes changed on disk. */
    suspend fun invalidateDerived(document: Document, resetProgress: Boolean) {
        sessionManager.closeDocument(document.id)
        tileCache.clearDocument(document.id)
        thumbnails.delete(document.id)
        contentRepository.deleteDerivedData(document.id)
        if (resetProgress) {
            val now = System.currentTimeMillis()
            runCatching { readingProgressRepository.saveProgress(ReadingProgress(document.id, 0, 0f, null, now)) }
            runCatching { ttsProgressRepository.clear(document.id) }
        }
    }

    /** Called by the viewer when the opened file reports a different page count than stored. */
    suspend fun handleContentChange(document: Document, newPageCount: Int) {
        invalidateDerived(document, resetProgress = true)
        documentRepository.updateDocument(
            document.copy(
                pageCount = newPageCount,
                structureAt = null,
                lastIndexedAt = null,
                indexingState = IndexingState.NONE,
                textLayerAvailable = null,
                thumbnailPath = null,
            ),
        )
    }
}
