package com.pdfreader.core.filesystem

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.pdfreader.core.pdfengine.engine.PdfFileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * PdfFileProvider backed by the Storage Access Framework.
 *
 * Rendering engines consume a ParcelFileDescriptor directly, without copying the document.
 * PDFBox needs a seekable java.io.File: local file URIs are used in place; content URIs are
 * materialised into a bounded private cache copy validated by (size, lastModified).
 */
@Singleton
class AndroidPdfFileProvider @Inject constructor(
    private val saf: SafFileSystem,
    private val workCache: WorkFileCache,
) : PdfFileProvider {

    override fun openDescriptor(uri: String): ParcelFileDescriptor = saf.openDescriptor(uri)

    override fun localFile(uri: String, cacheKey: String): File? {
        val parsed = Uri.parse(uri)
        if (parsed.scheme == "file") {
            val file = parsed.path?.let { File(it) } ?: return null
            return file.takeIf { it.exists() && it.isFile && saf.isAccessible(uri) }
        }
        return workCache.materialize(uri, cacheKey, saf)
    }

    override fun isAccessible(uri: String): Boolean = saf.isAccessible(uri)
}

/**
 * Bounded cache of materialised copies of content-URI documents, needed only by engines
 * that require a seekable file. Cache files are validated against the provider's current
 * size and last-modified metadata and evicted LRU when the directory exceeds its cap.
 */
@Singleton
class WorkFileCache @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val dir: File get() = File(context.cacheDir, "pdf-work").apply { mkdirs() }

    fun materialize(uri: String, cacheKey: String, saf: SafFileSystem): File? {
        val safeKey = cacheKey.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        val target = File(dir, "$safeKey.pdf")
        val metaFile = File(dir, "$safeKey.meta")
        val meta = saf.queryMeta(uri)
        if (meta != null && !meta.exists) return null
        val stamp = "${meta?.sizeBytes ?: -1}:${meta?.lastModified ?: -1}:$uri"
        if (target.exists() && target.length() > 0 && metaFile.exists() &&
            runCatching { metaFile.readText() }.getOrNull() == stamp
        ) {
            target.setLastModified(System.currentTimeMillis())
            return target
        }
        return try {
            val tmp = File(dir, "$safeKey.tmp")
            saf.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            } ?: return null
            if (tmp.length() == 0L) {
                tmp.delete()
                return null
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            runCatching { metaFile.writeText(stamp) }
            enforceLimit()
            target
        } catch (e: Throwable) {
            runCatching { File(dir, "$safeKey.tmp").delete() }
            null
        }
    }

    fun totalBytes(): Long = dir.listFiles()?.filter { it.isFile && it.extension == "pdf" }?.sumOf { it.length() } ?: 0L

    fun enforceLimit(maxBytes: Long = MAX_BYTES) {
        val files = dir.listFiles()?.filter { it.isFile && it.extension == "pdf" }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            val size = file.length()
            val meta = File(dir, file.nameWithoutExtension + ".meta")
            if (file.delete()) {
                total -= size
                meta.delete()
            }
        }
    }

    fun clear(): Long {
        val freed = totalBytes()
        dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        return freed
    }

    companion object {
        const val MAX_BYTES = 256L * 1024 * 1024
    }
}
