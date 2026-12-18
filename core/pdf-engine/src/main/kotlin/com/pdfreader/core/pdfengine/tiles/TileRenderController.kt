package com.pdfreader.core.pdfengine.tiles

import android.graphics.Bitmap
import com.pdfreader.core.common.metrics.PerformanceMetrics
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.model.ProcessingLane
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfHandle
import com.pdfreader.core.pdfengine.engine.PdfRenderRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Coordinates tile rendering for the viewer and thumbnails:
 *  - cache lookup before any engine work;
 *  - single-flight de-duplication per [TileKey] (concurrent requests join the running one);
 *  - scheduling through the [ProcessingCoordinator] on the RENDER lane;
 *  - cooperative cancellation: a cancelled leader discards its bitmap, waiting followers
 *    that are still active simply receive null and will request again if still visible;
 *  - adjacent-page prefetch and low-resolution previews.
 */
@Singleton
class TileRenderController @Inject constructor(
    private val engine: PdfEngine,
    private val coordinator: ProcessingCoordinator,
    val cache: PdfTileCache,
) {
    private val lock = Any()
    private val inFlight = HashMap<TileKey, CompletableDeferred<Bitmap?>>()

    suspend fun loadTile(
        handle: PdfHandle,
        spec: TileSpec,
        priority: Priority,
        tier: TileTier = if (priority.level <= Priority.P1.level) TileTier.VISIBLE else TileTier.ADJACENT,
    ): Bitmap? {
        cache.get(spec.key)?.let { return it }

        var leader = false
        val deferred: CompletableDeferred<Bitmap?>
        synchronized(lock) {
            val existing = inFlight[spec.key]
            if (existing != null) {
                deferred = existing
            } else {
                deferred = CompletableDeferred()
                inFlight[spec.key] = deferred
                leader = true
            }
        }

        if (!leader) {
            return try {
                deferred.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                null
            } catch (e: Throwable) {
                null
            }
        }

        try {
            val bitmap = coordinator.run(priority, ProcessingLane.RENDER) {
                PerformanceMetrics.timedSuspend("tile_render_ms") {
                    engine.renderPage(handle, spec.renderRequest())
                }
            }
            if (tier == TileTier.VISIBLE) cache.putVisible(spec.key, bitmap) else cache.putAdjacent(spec.key, bitmap)
            PerformanceMetrics.increment("tiles_rendered")
            deferred.complete(bitmap)
            return bitmap
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (e: Throwable) {
            PerformanceMetrics.increment("tile_render_failures")
            deferred.completeExceptionally(e)
            return null
        } finally {
            synchronized(lock) {
                if (inFlight[spec.key] === deferred) inFlight.remove(spec.key)
            }
        }
    }

    /** Progressively renders all tiles of an adjacent page into L2 at low priority (P3). */
    suspend fun prefetchPage(handle: PdfHandle, pageIndex: Int, pageAspect: Float, level: TileLevel) {
        if (pageIndex < 0 || pageIndex >= handle.pageCount) return
        val specs = TileGrid.tiles(handle.documentId, pageIndex, pageAspect, level)
        for (spec in specs) {
            currentCoroutineContext().ensureActive()
            if (cache.peek(spec.key)) continue
            loadTile(handle, spec, Priority.P3, TileTier.ADJACENT) ?: return
        }
    }

    /** Low-resolution full-page bitmap kept in the L3 preview cache. */
    suspend fun loadPagePreview(
        handle: PdfHandle,
        pageIndex: Int,
        pageAspect: Float,
        widthPx: Int = 320,
    ): Bitmap? {
        if (pageIndex < 0 || pageIndex >= handle.pageCount) return null
        val w = widthPx.coerceIn(64, 1024)
        val cacheKey = previewKey(handle.documentId, pageIndex, w)
        cache.getPreview(cacheKey)?.let { return it }
        return try {
            val h = (w * pageAspect.coerceIn(0.2f, 8f)).roundToInt().coerceIn(1, 2048)
            val bitmap = coordinator.run(Priority.P4, ProcessingLane.RENDER) {
                engine.renderPage(handle, PdfRenderRequest(pageIndex, PageRect.FULL, w, h))
            }
            cache.putPreview(cacheKey, bitmap)
            bitmap
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PerformanceMetrics.increment("preview_render_failures")
            null
        }
    }

    fun inFlightCount(): Int = synchronized(lock) { inFlight.size }

    companion object {
        fun previewKey(documentId: String, pageIndex: Int, widthPx: Int): String =
            "preview:$documentId:$pageIndex:$widthPx"
    }
}
