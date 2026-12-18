package com.pdfreader.feature.library.data

import android.content.Context
import android.graphics.Bitmap
import com.pdfreader.core.common.model.Document
import com.pdfreader.core.common.port.ThumbnailStore
import com.pdfreader.core.common.repository.DocumentRepository
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfSessionManager
import com.pdfreader.core.pdfengine.tiles.TileRenderController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Generates and caches page-0 thumbnails as JPEG files in the thumbnail cache directory. */
@Singleton
class ThumbnailGenerator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionManager: PdfSessionManager,
    private val engine: PdfEngine,
    private val tileController: TileRenderController,
    private val thumbnails: ThumbnailStore,
    private val documentRepository: DocumentRepository,
) {
    suspend fun ensureThumbnail(document: Document, force: Boolean = false): String? {
        val path = thumbnails.pathFor(document.id)
        if (!force && thumbnails.exists(document.id) && document.thumbnailPath == path) return path
        if (!document.accessible) return null
        return try {
            val handle = sessionManager.acquire(document.id, document.uri)
            try {
                val aspect = runCatching { engine.pageInfo(handle, 0) }.getOrNull()
                    ?.let { (it.heightPoints / it.widthPoints).takeIf { r -> r.isFinite() && r > 0f } }
                    ?: 1.414f
                val bitmap = tileController.loadPagePreview(handle, 0, aspect.coerceIn(0.3f, 3f), WIDTH_PX) ?: return null
                val file = File(path)
                file.parentFile?.mkdirs()
                val ok = FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out) }
                if (!ok) return null
                documentRepository.updateThumbnail(document.id, path)
                path
            } finally {
                sessionManager.release(handle)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
    }

    companion object {
        const val WIDTH_PX = 240
    }
}
