package com.pdfreader.core.filesystem

import android.content.Context
import com.pdfreader.core.common.port.ThumbnailStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent thumbnail cache on disk (cacheDir/thumbnails). Thumbnails can always be
 * regenerated from the PDF, so deleting them during cache cleanup is safe.
 */
@Singleton
class ThumbnailStoreImpl @Inject constructor(
    @ApplicationContext context: Context,
) : ThumbnailStore {
    private val dir: File = File(context.cacheDir, "thumbnails").apply { mkdirs() }

    override fun pathFor(documentId: String): String = File(dir, "${safe(documentId)}.jpg").absolutePath

    override fun exists(documentId: String): Boolean = File(pathFor(documentId)).let { it.exists() && it.length() > 0 }

    override fun delete(documentId: String) {
        runCatching { File(pathFor(documentId)).delete() }
    }

    override fun totalBytes(): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    override fun clear(): Long {
        val freed = totalBytes()
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        return freed
    }

    fun enforceLimit(maxBytes: Long = MAX_BYTES) {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private fun safe(key: String) = key.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)

    companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
        const val WIDTH_PX = 240
    }
}

/**
 * Temporary TTS audio files (cacheDir/tts-audio/<session>/chunk_N.wav). A session directory
 * belongs to one playback run; files are deleted as soon as they have been played and the
 * whole directory is removed on stop/jump. The directory is also capped and cleaned LRU.
 */
@Singleton
class TtsAudioCache @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val root: File = File(context.cacheDir, "tts-audio").apply { mkdirs() }

    fun sessionDir(sessionId: String): File = File(root, safe(sessionId)).apply { mkdirs() }

    fun fileFor(sessionId: String, chunkOrdinal: Int): File =
        File(sessionDir(sessionId), "chunk_${chunkOrdinal.coerceAtLeast(0)}.wav")

    fun deleteFile(file: File) {
        runCatching { file.delete() }
    }

    fun deleteSession(sessionId: String) {
        runCatching { File(root, safe(sessionId)).deleteRecursively() }
    }

    fun totalBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun enforceLimit(maxBytes: Long = MAX_BYTES) {
        var total = totalBytes()
        if (total <= maxBytes) return
        val sessions = root.listFiles()?.filter { it.isDirectory }?.sortedBy { it.lastModified() } ?: return
        for (session in sessions) {
            if (total <= maxBytes) break
            val size = session.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            if (session.deleteRecursively()) total -= size
        }
    }

    fun clear(): Long {
        val freed = totalBytes()
        root.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        return freed
    }

    /** Removes session directories that have not been touched for [maxAgeMillis]. */
    fun cleanupStale(maxAgeMillis: Long = 24L * 60 * 60 * 1000, now: Long = System.currentTimeMillis()): Long {
        var freed = 0L
        val sessions = root.listFiles()?.filter { it.isDirectory } ?: return 0L
        for (session in sessions) {
            val lastModified = session.walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() } ?: session.lastModified()
            if (now - lastModified > maxAgeMillis) {
                val size = session.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                if (session.deleteRecursively()) freed += size
            }
        }
        return freed
    }

    private fun safe(key: String) = key.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)

    companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
    }
}

/** Aggregates the temporary caches and enforces their limits. Never touches Room user data. */
@Singleton
class CacheManager @Inject constructor(
    private val thumbnails: ThumbnailStoreImpl,
    private val ttsAudio: TtsAudioCache,
    private val workFiles: WorkFileCache,
) {
    data class Usage(val thumbnailsBytes: Long, val workFilesBytes: Long, val ttsAudioBytes: Long) {
        val totalBytes: Long get() = thumbnailsBytes + workFilesBytes + ttsAudioBytes
    }

    fun usage(): Usage = Usage(
        thumbnailsBytes = thumbnails.totalBytes(),
        workFilesBytes = workFiles.totalBytes(),
        ttsAudioBytes = ttsAudio.totalBytes(),
    )

    fun enforceLimits() {
        thumbnails.enforceLimit()
        ttsAudio.enforceLimit()
        workFiles.enforceLimit()
    }

    /** Removes only temporary caches; annotations, bookmarks, progress and preferences stay. */
    fun clearAll(): Long = thumbnails.clear() + ttsAudio.clear() + workFiles.clear()

    /** Enforces size caps and deletes TTS sessions older than a day. */
    fun cleanupStale(): Long {
        enforceLimits()
        return ttsAudio.cleanupStale()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FilesystemModule {
    @Binds
    @Singleton
    abstract fun bindPdfFileProvider(impl: AndroidPdfFileProvider): com.pdfreader.core.pdfengine.engine.PdfFileProvider

    @Binds
    @Singleton
    abstract fun bindThumbnailStore(impl: ThumbnailStoreImpl): ThumbnailStore
}
