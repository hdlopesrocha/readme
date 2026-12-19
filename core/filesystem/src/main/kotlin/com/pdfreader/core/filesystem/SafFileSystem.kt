package com.pdfreader.core.filesystem

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.pdfreader.core.common.model.DiscoveredPdf
import com.pdfreader.core.common.model.DocumentSource
import com.pdfreader.core.common.port.AppException
import com.pdfreader.core.common.port.ErrorKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * All document storage access lives here: Storage Access Framework tree grants plus an
 * optional direct filesystem mode (file:// trees and storage-volume browsing) backed by the
 * "All files access" permission on Android 11+ or READ_EXTERNAL_STORAGE on older releases.
 * SAF remains the default and requires no broad storage permission.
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

    data class StorageVolumeInfo(
        val label: String,
        val path: String,
        val removable: Boolean,
        val primary: Boolean,
    )

    // ---------------------------------------------------------------- storage access

    /**
     * True when shared storage and removable SD cards can be read directly through
     * java.io.File. On API 30+ this is "All files access" (Settings); on API 26-29 it is the
     * legacy READ_EXTERNAL_STORAGE runtime permission (with legacy external storage enabled).
     */
    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    /** API 26-29 request READ_EXTERNAL_STORAGE at runtime; API 30+ uses the Settings screen. */
    fun requiresRuntimeStoragePermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R

    /**
     * Settings intents for granting "All files access" on Android 11+. The first targets this
     * app directly; the second opens the global list as a fallback for OEM settings variants.
     */
    fun allFilesAccessIntents(): List<Intent> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val packageUri = Uri.fromParts("package", context.packageName, null)
        return listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        )
    }

    /**
     * Enumerates mounted storage volumes (internal shared storage and removable SD cards).
     * Information comes from StorageManager on API 30+ and from the app's external files
     * directories on older platforms.
     */
    fun storageVolumes(): List<StorageVolumeInfo> {
        val byPath = LinkedHashMap<String, StorageVolumeInfo>()
        fun addVolume(dir: File?, label: String, removable: Boolean, primary: Boolean) {
            if (dir == null) return
            val exists = runCatching { dir.exists() && dir.isDirectory }.getOrDefault(false)
            if (!exists) return
            val path = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            byPath.putIfAbsent(path, StorageVolumeInfo(label, path, removable, primary))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = runCatching { context.getSystemService(StorageManager::class.java) }.getOrNull()
            val volumes = runCatching { manager?.storageVolumes }.getOrNull().orEmpty()
            for (volume in volumes) {
                val dir = runCatching { volume.directory }.getOrNull() ?: continue
                val state = runCatching { volume.state }.getOrNull()
                if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
                val label = runCatching { volume.getDescription(context) }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: if (volume.isPrimary) "Internal storage" else "SD card"
                addVolume(dir, label, volume.isRemovable, volume.isPrimary)
            }
        }

        // Fallback (and additional removable-volume discovery): primary external storage plus
        // every other app external files root stripped down to its volume root.
        val primary = Environment.getExternalStorageDirectory()
        val primaryState = runCatching { Environment.getExternalStorageState(primary) }.getOrNull()
        if (primaryState == Environment.MEDIA_MOUNTED || primaryState == Environment.MEDIA_MOUNTED_READ_ONLY) {
            addVolume(primary, "Internal storage", removable = false, primary = true)
        }
        val primaryPath = runCatching { primary.canonicalPath }.getOrDefault(primary.absolutePath)
        for (dir in context.getExternalFilesDirs(null)) {
            val path = dir?.absolutePath ?: continue
            val rootPath = path.substringBefore("/Android/data")
            if (rootPath.isBlank()) continue
            val root = File(rootPath)
            val canonical = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
            if (canonical == primaryPath) continue
            val state = runCatching { Environment.getExternalStorageState(root) }.getOrNull()
            if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
            addVolume(root, "SD card", removable = true, primary = false)
        }
        return byPath.values.sortedWith(
            compareBy<StorageVolumeInfo> { !it.primary }
                .thenBy { !it.removable }
                .thenBy { it.label.lowercase(Locale.ROOT) },
        )
    }

    // ---------------------------------------------------------------- permissions

    fun hasPersistedPermission(treeUri: String): Boolean {
        val uri = Uri.parse(treeUri)
        if (uri.isFileScheme()) {
            val file = uri.toFileOrNull() ?: return false
            return canAccessFile(file)
        }
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }.getOrDefault(false)
    }

    fun persistTreePermission(treeUri: Uri) {
        if (treeUri.isFileScheme()) {
            val file = treeUri.toFileOrNull()
                ?: throw AppException(ErrorKind.FILE_NOT_FOUND, "Invalid folder path")
            if (!file.exists() || !file.isDirectory) {
                throw AppException(ErrorKind.FILE_NOT_FOUND, "The selected folder no longer exists")
            }
            if (!canAccessFile(file)) {
                throw AppException(ErrorKind.PERMISSION_REVOKED, "File access permission is required to read this folder")
            }
            return
        }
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
        if (Uri.parse(treeUri).isFileScheme()) return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun displayNameForTree(treeUri: Uri): String {
        if (treeUri.isFileScheme()) {
            val file = treeUri.toFileOrNull() ?: return "Folder"
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            storageVolumes().firstOrNull { it.path == canonical }?.let { return it.label }
            return file.name.ifBlank { "Storage" }
        }
        val fromFile = runCatching { DocumentFile.fromTreeUri(context, treeUri)?.name }.getOrNull()
        if (!fromFile.isNullOrBlank()) return fromFile
        val decoded = Uri.decode(treeUri.lastPathSegment ?: "Folder")
        val tail = decoded.substringAfterLast('/').substringAfterLast(':')
        return tail.ifBlank { "Folder" }
    }

    // ---------------------------------------------------------------- browsing

    /** True if a granted tree root can still be opened (SAF permission or direct file access). */
    fun isTreeAccessible(treeUri: Uri): Boolean {
        if (treeUri.isFileScheme()) {
            val file = treeUri.toFileOrNull() ?: return false
            return runCatching { file.isDirectory && canAccessFile(file) }.getOrDefault(false)
        }
        return resolveFolder(treeUri, "") != null
    }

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
        if (treeUri.isFileScheme()) {
            val root = treeUri.toFileOrNull() ?: return emptyList()
            if (!canAccessFile(root)) return emptyList()
            return listFileDirectory(root, relativePath)
        }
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
     * Lists folders and PDFs inside an absolute path on a mounted storage volume. Requires
     * "All files access" and refuses paths outside known storage volumes.
     */
    fun listStorageDirectory(directoryPath: String): List<DocumentEntry> {
        if (!hasAllFilesAccess()) return emptyList()
        val target = File(directoryPath)
        val targetCanonical = runCatching { target.canonicalFile }.getOrNull() ?: return emptyList()
        val volume = storageVolumes()
            .filter { targetCanonical.path == it.path || targetCanonical.path.startsWith(it.path + File.separator) }
            .maxByOrNull { it.path.length }
            ?: return emptyList()
        val relative = targetCanonical.path
            .removePrefix(volume.path)
            .trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
        return listFileDirectory(File(volume.path), relative)
    }

    private fun listFileDirectory(root: File, relativePath: String): List<DocumentEntry> {
        val dir = resolveFileDirectory(root, relativePath) ?: return emptyList()
        val children = try {
            dir.listFiles()
        } catch (e: Throwable) {
            null
        } ?: return emptyList()
        val out = ArrayList<DocumentEntry>()
        for (file in children) {
            val name = file.name
            if (name.isBlank() || name.startsWith(".")) continue
            if (isSymbolicLink(file)) continue
            val isDir = runCatching { file.isDirectory }.getOrDefault(false)
            if (!isDir && !runCatching { file.isFile }.getOrDefault(false)) continue
            val isPdf = !isDir && isPdfFile(name, null)
            out.add(
                DocumentEntry(
                    name = name,
                    uri = Uri.fromFile(file),
                    isDirectory = isDir,
                    isPdf = isPdf,
                    sizeBytes = if (isDir) 0L else runCatching { file.length() }.getOrDefault(0L),
                    lastModified = runCatching { file.lastModified() }.getOrDefault(0L),
                ),
            )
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
        if (treeUri.isFileScheme()) {
            return scanFilePdfs(treeUri, folderId, rootRelativePath, onBatch)
        }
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

    private suspend fun scanFilePdfs(
        treeUri: Uri,
        folderId: Long?,
        rootRelativePath: String,
        onBatch: suspend (List<DiscoveredPdf>) -> Unit,
    ): ScanSummary {
        val root = treeUri.toFileOrNull() ?: return ScanSummary(0, 0, inaccessible = true)
        if (!runCatching { root.exists() && root.isDirectory }.getOrDefault(false) || !canAccessFile(root)) {
            return ScanSummary(0, 0, inaccessible = true)
        }
        val rootCanonical = runCatching { root.canonicalFile }.getOrNull()
            ?: return ScanSummary(0, 0, inaccessible = true)
        val queue = ArrayDeque<Pair<File, String>>()
        queue.add(rootCanonical to rootRelativePath.trim('/'))
        val visitedDirs = HashSet<String>()
        val batch = ArrayList<DiscoveredPdf>()
        var discovered = 0
        var visited = 0
        var inaccessible = false

        while (queue.isNotEmpty() && visited < MAX_DIRECTORIES) {
            if (!currentCoroutineContext().isActive) break
            val (dir, path) = queue.removeFirst()
            val dirCanonical = runCatching { dir.canonicalFile }.getOrNull() ?: continue
            if (!isPathWithin(dirCanonical, rootCanonical)) continue
            if (!visitedDirs.add(dirCanonical.path)) continue
            val isRootDir = dirCanonical.path == rootCanonical.path
            visited++
            val children = try {
                dirCanonical.listFiles()
            } catch (e: SecurityException) {
                if (isRootDir) inaccessible = true
                continue
            } catch (e: Throwable) {
                if (isRootDir) inaccessible = true
                continue
            }
            if (children == null) {
                if (isRootDir) inaccessible = true
                continue
            }
            for (file in children) {
                val name = file.name
                if (name.isBlank() || name.startsWith(".")) continue
                if (isSymbolicLink(file)) continue
                val childPath = if (path.isEmpty()) name else "$path/$name"
                val isDir = runCatching { file.isDirectory }.getOrDefault(false)
                if (isDir) {
                    queue.add(file to childPath)
                } else if (isPdfFile(name, null)) {
                    batch.add(
                        DiscoveredPdf(
                            uri = Uri.fromFile(file).toString(),
                            displayName = name,
                            sizeBytes = runCatching { file.length() }.getOrDefault(0L),
                            lastModified = runCatching { file.lastModified() }.getOrDefault(0L),
                            relativePath = childPath,
                            folderId = folderId,
                            source = DocumentSource.FILESYSTEM,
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
     * only files the system exposes to this application; with "All files access" granted it
     * also returns PDFs from removable volumes. Any failure yields an empty list.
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
            if (uri.isFileScheme()) {
                val file = uri.toFileOrNull() ?: return null
                val exists = file.exists()
                return DocumentMeta(
                    displayName = file.name,
                    sizeBytes = if (exists) file.length() else 0L,
                    lastModified = if (exists) file.lastModified() else 0L,
                    exists = exists,
                )
            }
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
        if (uri.isFileScheme()) {
            // Local file URI (used for direct storage browsing, app-owned files and tests).
            val file = uri.toFileOrNull() ?: throw AppException(ErrorKind.FILE_NOT_FOUND, "Invalid file URI")
            return try {
                if (!file.exists() || !file.isFile) {
                    throw AppException(ErrorKind.FILE_NOT_FOUND, "The document no longer exists")
                }
                if (!canAccessFile(file)) {
                    throw AppException(ErrorKind.PERMISSION_REVOKED, "Permission to access the document was denied")
                }
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (e: AppException) {
                throw e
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
            val uri = Uri.parse(uriString)
            if (uri.isFileScheme()) {
                val file = uri.toFileOrNull() ?: return null
                if (!canAccessFile(file)) return null
                FileInputStream(file)
            } else {
                context.contentResolver.openInputStream(uri)
            }
        } catch (e: Throwable) {
            null
        }
    }

    fun isAccessible(uriString: String): Boolean {
        return try {
            val uri = Uri.parse(uriString)
            if (uri.isFileScheme()) {
                val file = uri.toFileOrNull() ?: return false
                file.isFile && canAccessFile(file)
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
            }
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
            openInputStream(uriString)?.use { input ->
                val head = ByteArray(64 * 1024)
                val headRead = readUpTo(input, head)
                if (headRead > 0) digest.update(head, 0, headRead)
                if (sizeBytes > headRead) {
                    // Read the tail using the descriptor when possible.
                    try {
                        openDescriptor(uriString).use { descriptor ->
                            FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                                val tailLen = minOf(64L * 1024, sizeBytes).toInt()
                                val tail = java.nio.ByteBuffer.allocate(tailLen)
                                channel.position((sizeBytes - tailLen).coerceAtLeast(0))
                                while (tail.hasRemaining() && channel.read(tail) > 0) Unit
                                digest.update(tail.array(), 0, tail.position())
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

    // ---------------------------------------------------------------- direct file helpers

    private fun appPrivateRoots(): List<File> {
        val roots = ArrayList<File>()
        context.filesDir?.let(roots::add)
        context.cacheDir?.let(roots::add)
        context.externalCacheDir?.let(roots::add)
        context.getExternalFilesDirs(null).filterNotNull().forEach(roots::add)
        return roots
    }

    private fun isAppPrivatePath(file: File): Boolean {
        val target = runCatching { file.canonicalPath }.getOrNull() ?: file.absolutePath
        return appPrivateRoots().any { base ->
            val basePath = runCatching { base.canonicalPath }.getOrNull() ?: base.absolutePath
            target == basePath || target.startsWith(basePath + File.separator)
        }
    }

    private fun canAccessFile(file: File): Boolean {
        val readable = runCatching { file.exists() && file.canRead() }.getOrDefault(false)
        if (!readable) return false
        return isAppPrivatePath(file) || hasAllFilesAccess()
    }

    private fun resolveFileDirectory(root: File, relativePath: String): File? {
        if (!runCatching { root.isDirectory && root.canRead() }.getOrDefault(false)) return null
        val rootCanonical = runCatching { root.canonicalFile }.getOrNull() ?: return null
        var current = rootCanonical
        if (relativePath.isNotBlank()) {
            for (segment in relativePath.split('/')) {
                if (segment.isEmpty()) continue
                if (segment == "." || segment == "..") return null
                val candidate = File(current, segment)
                val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
                if (canonical != rootCanonical && !canonical.path.startsWith(rootCanonical.path + File.separator)) {
                    return null
                }
                current = canonical
            }
        }
        if (!runCatching { current.isDirectory && current.canRead() }.getOrDefault(false)) return null
        return current
    }

    private fun isPathWithin(target: File, root: File): Boolean {
        val targetPath = runCatching { target.canonicalPath }.getOrDefault(target.absolutePath)
        val rootPath = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
        return targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)
    }

    private fun isSymbolicLink(file: File): Boolean =
        runCatching { java.nio.file.Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)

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

private fun Uri.isFileScheme(): Boolean = scheme == "file"

private fun Uri.toFileOrNull(): File? = path?.takeIf { it.isNotBlank() }?.let(::File)
