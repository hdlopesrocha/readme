package com.pdfreader.core.filesystem

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.pdfreader.core.common.model.DiscoveredPdf
import com.pdfreader.core.common.model.DocumentSource
import com.pdfreader.core.common.port.AppException
import com.pdfreader.core.common.port.ErrorKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * All Storage Access Framework access lives here. The application only reads folders that
 * the user explicitly authorised through ACTION_OPEN_DOCUMENT_TREE and for which a
 * persistable URI permission has been taken.
 */
@Singleton
class SafFileSystem @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class DocumentEntry(
        val name: String,
        val uri: Uri,
        val isDirectory: Boolean,
        val isPdf: Boolean,
        val sizeBytes: Long,
        val lastModified: Long,
    )

    data class ScanSummary(val discovered: Int, val directoriesVisited: Int, val inaccessible: Boolean)

    data class DocumentMeta(
        val displayName: String?,
        val sizeBytes: Long,
        val lastModified: Long,
        val exists: Boolean,
    )

    // ---------------------------------------------------------------- permissions

    fun hasPersistedPermission(treeUri: String): Boolean = runCatching {
        val uri = Uri.parse(treeUri)
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }.getOrDefault(false)

    fun persistTreePermission(treeUri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (e: SecurityException) {
            throw AppException(ErrorKind.PERMISSION_REVOKED, "Could not persist permission for the selected folder", e)
        }
    }

    fun releaseTreePermission(treeUri: String) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun displayNameForTree(treeUri: Uri): String {
        val fromFile = runCatching { DocumentFile.fromTreeUri(context, treeUri)?.name }.getOrNull()
        if (!fromFile.isNullOrBlank()) return fromFile
        val decoded = Uri.decode(treeUri.lastPathSegment ?: "Folder")
        val tail = decoded.substringAfterLast('/').substringAfterLast(':')
        return tail.ifBlank { "Folder" }
    }

    // ---------------------------------------------------------------- browsing

    /** Resolves a sub-folder of a granted tree, or null if missing or inaccessible. */
    fun resolveFolder(treeUri: Uri, relativePath: String): DocumentFile? {
        return try {
            var current = DocumentFile.fromTreeUri(context, treeUri) ?: return null
            if (!current.exists() || !current.isDirectory) return null
            if (relativePath.isNotBlank()) {
                for (segment in relativePath.split('/').filter { it.isNotBlank() }) {
                    current = current.findFile(segment) ?: return null
                    if (!current.isDirectory || !current.exists()) return null
                }
            }
            current
        } catch (e: SecurityException) {
            null
        } catch (e: Throwable) {
            null
        }
    }

    fun listChildren(treeUri: Uri, relativePath: String): List<DocumentEntry> {
        val dir = resolveFolder(treeUri, relativePath) ?: return emptyList()
        val out = ArrayList<DocumentEntry>()
        try {
            for (file in dir.listFiles()) {
                val name = file.name ?: continue
                if (name.startsWith(".")) continue
                val isDir = file.isDirectory
                val isPdf = !isDir && isPdfFile(name, file.type)
                out.add(
                    DocumentEntry(
                        name = name,
                        uri = file.uri,
                        isDirectory = isDir,
                        isPdf = isPdf,
                        sizeBytes = if (isDir) 0L else runCatching { file.length() }.getOrDefault(0L),
                        lastModified = runCatching { file.lastModified() }.getOrDefault(0L),
                    ),
                )
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: Throwable) {
            return emptyList()
        }
        return out.sortedWith(compareBy<DocumentEntry> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    /**
     * Breadth-first recursive scan of a granted tree. PDFs are delivered in batches so the
     * caller can persist incrementally. Cancellation is cooperative.
     */
    suspend fun scanPdfs(
        treeUri: Uri,
        folderId: Long?,
        rootRelativePath: String = "",
        onBatch: suspend (List<DiscoveredPdf>) -> Unit,
    ): ScanSummary {
        val root = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (e: Throwable) {
            null
        }
        if (root == null || !root.exists() || !root.isDirectory || !root.canRead()) {
            return ScanSummary(0, 0, inaccessible = true)
        }
        val queue = ArrayDeque<Pair<DocumentFile, String>>()
        queue.add(root to rootRelativePath.trim('/'))
        val batch = ArrayList<DiscoveredPdf>()
        var discovered = 0
        var visited = 0
        var inaccessible = false

        while (queue.isNotEmpty() && visited < MAX_DIRECTORIES) {
            if (!currentCoroutineContext().isActive) break
            val (dir, path) = queue.removeFirst()
            visited++
            val children = try {
                dir.listFiles()
            } catch (e: SecurityException) {
                inaccessible = true
                continue
            } catch (e: Throwable) {
                inaccessible = true
                continue
            }
            for (file in children) {
                val name = file.name ?: continue
                if (name.startsWith(".")) continue
                val childPath = if (path.isEmpty()) name else "$path/$name"
                val isDir = try {
                    file.isDirectory
                } catch (e: Throwable) {
                    false
                }
                if (isDir) {
                    queue.add(file to childPath)
                } else if (isPdfFile(name, runCatching { file.type }.getOrNull())) {
                    batch.add(
                        DiscoveredPdf(
                            uri = file.uri.toString(),
                            displayName = name,
                            sizeBytes = runCatching { file.length() }.getOrDefault(0L),
                            lastModified = runCatching { file.lastModified() }.getOrDefault(0L),
                            relativePath = childPath,
                            folderId = folderId,
                            source = DocumentSource.SAF_TREE,
                        ),
                    )
                    discovered++
                    if (batch.size >= BATCH_SIZE) {
                        onBatch(batch.toList())
                        batch.clear()
                    }
                }
            }
        }
        if (batch.isNotEmpty()) onBatch(batch.toList())
        return ScanSummary(discovered, visited, inaccessible)
    }

    /**
     * Best-effort MediaStore discovery of PDFs. Under scoped storage the query may return
     * only files the system exposes to this application; any failure yields an empty list.
     */
    fun discoverMediaStorePdfs(): List<DiscoveredPdf> {
        val results = ArrayList<DiscoveredPdf>()
        try {
            val collection = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
            )
            val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) LIKE ?"
            val args = arrayOf("application/pdf", "%.pdf")
            context.contentResolver.query(
                collection,
                projection,
                selection,
                args,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                while (cursor.moveToNext() && results.size < MAX_MEDIASTORE_RESULTS) {
                    val name = cursor.getString(nameCol) ?: continue
                    val id = cursor.getLong(idCol)
                    val size = cursor.getLong(sizeCol)
                    val modified = cursor.getLong(dateCol) * 1000L
                    val uri = ContentUris.withAppendedId(collection, id)
                    val idString = documentIdForUri(uri.toString())
                    results.add(
                        DiscoveredPdf(
                            uri = uri.toString(),
                            displayName = name,
                            sizeBytes = size,
                            lastModified = modified,
                            relativePath = name,
                            folderId = null,
                            source = DocumentSource.MEDIA_STORE,
                        ),
                    )
                }
            }
        } catch (e: Throwable) {
            // Scoped storage may hide non-media files from MediaStore; this source is optional.
        }
        return results
    }

    // ---------------------------------------------------------------- metadata and streams

    fun queryMeta(uriString: String): DocumentMeta? {
        return try {
            val uri = Uri.parse(uriString)
            val file = DocumentFile.fromSingleUri(context, uri) ?: return null
            val exists = file.exists()
            DocumentMeta(
                displayName = file.name,
                sizeBytes = file.length(),
                lastModified = file.lastModified(),
                exists = exists,
            )
        } catch (e: SecurityException) {
            null
        } catch (e: Throwable) {
            null
        }
    }

    fun openDescriptor(uriString: String): ParcelFileDescriptor {
        val uri = Uri.parse(uriString)
        if (uri.scheme == "file") {
            // Local file URI (used for files inside the app's own external files directory and tests).
            val path = uri.path ?: throw AppException(ErrorKind.FILE_NOT_FOUND, "Invalid file URI")
            return try {
                ParcelFileDescriptor.open(java.io.File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (e: FileNotFoundException) {
                throw AppException(ErrorKind.FILE_NOT_FOUND, "The document no longer exists", e)
            } catch (e: SecurityException) {
                throw AppException(ErrorKind.PERMISSION_REVOKED, "Permission to access the document was denied", e)
            } catch (e: Throwable) {
                throw AppException(ErrorKind.FILE_INACCESSIBLE, "The document cannot be opened: ${e.message}", e)
            }
        }
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw AppException(ErrorKind.FILE_INACCESSIBLE, "The document provider returned no file")
        } catch (e: SecurityException) {
            throw AppException(ErrorKind.PERMISSION_REVOKED, "Permission to access the document was revoked", e)
        } catch (e: FileNotFoundException) {
            throw AppException(ErrorKind.FILE_NOT_FOUND, "The document no longer exists", e)
        } catch (e: AppException) {
            throw e
        } catch (e: Throwable) {
            throw AppException(ErrorKind.FILE_INACCESSIBLE, "The document cannot be opened: ${e.message}", e)
        }
    }

    fun openInputStream(uriString: String): InputStream? {
        return try {
            context.contentResolver.openInputStream(Uri.parse(uriString))
        } catch (e: Throwable) {
            null
        }
    }

    fun isAccessible(uriString: String): Boolean {
        return try {
            context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")?.use { true } ?: false
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Cheap content fingerprint: size, last modification and the SHA-256 of the first and
     * last 64 KB of the file. Returns null if the bytes cannot be read.
     */
    fun computeFingerprint(uriString: String, sizeBytes: Long, lastModified: Long): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("$sizeBytes:$lastModified:".toByteArray())
            context.contentResolver.openInputStream(Uri.parse(uriString))?.use { input ->
                val head = ByteArray(64 * 1024)
                val headRead = readUpTo(input, head)
                if (headRead > 0) digest.update(head, 0, headRead)
                if (sizeBytes > headRead) {
                    // Read the tail using the descriptor when possible.
                    try {
                        val pfd = context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
                        if (pfd != null) {
                            pfd.use { descriptor ->
                                java.io.FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                                    val tailLen = minOf(64L * 1024, sizeBytes).toInt()
                                    val tail = java.nio.ByteBuffer.allocate(tailLen)
                                    channel.position((sizeBytes - tailLen).coerceAtLeast(0))
                                    while (tail.hasRemaining() && channel.read(tail) > 0) Unit
                                    digest.update(tail.array(), 0, tail.position())
                                }
                            }
                        }
                    } catch (e: Throwable) {
                        // Tail is optional; head + metadata still form a usable fingerprint.
                    }
                }
            } ?: return null
            digest.digest().joinToString("") { "%02x".format(it) }.take(32)
        } catch (e: Throwable) {
            null
        }
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    companion object {
        const val MAX_DIRECTORIES = 5000
        const val MAX_MEDIASTORE_RESULTS = 500
        private const val BATCH_SIZE = 50
        private val PDF_NAME = Regex("\\.pdf$", RegexOption.IGNORE_CASE)

        fun isPdfFile(name: String, mimeType: String?): Boolean {
            if (!mimeType.isNullOrBlank() && mimeType.equals("application/pdf", ignoreCase = true)) return true
            return PDF_NAME.containsMatchIn(name)
        }

        /** Stable document identifier derived from the document URI. */
        fun documentIdForUri(uri: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.take(32)
        }
    }
}
