package com.pdfreader.feature.spatial.render

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import com.pdfreader.core.common.metrics.PerformanceMetrics
import com.pdfreader.core.common.model.PageRect
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.model.ProcessingLane
import com.pdfreader.core.pdfengine.engine.PdfEngine
import com.pdfreader.core.pdfengine.engine.PdfHandle
import com.pdfreader.core.pdfengine.engine.PdfRenderRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Lazy, memory-bounded full-page bitmap cache for spatial rendering. Only the pages requested
 * by the active spatial window are rasterised; adjacent prefetch is scheduled by the
 * ViewModel at lower priority. The cache tracks a byte budget derived from the heap class,
 * evicts least-recently-used pages, replaces low-resolution pages with higher-resolution
 * renders when a page becomes current, and clears on memory-pressure callbacks.
 */
@Singleton
class SpatialPageCache @Inject constructor(
    private val engine: PdfEngine,
    private val coordinator: ProcessingCoordinator,
    @ApplicationContext context: Context,
) {
    data class CachedPage(
        val documentId: String,
        val pageIndex: Int,
        val widthPx: Int,
        val bitmap: Bitmap,
        val version: Long,
        val bytes: Long,
    )

    private val appContext = context.applicationContext
    private val lock = Any()
    private val pages = LinkedHashMap<String, CachedPage>(4, 0.75f, true)
    private val versionCounter = AtomicLong(0L)
    private var bytesHeld = 0L
    val budgetBytes: Long

    init {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val heap = (am?.memoryClass ?: 128).toLong() * 1024L * 1024L
        budgetBytes = (heap / 10).coerceIn(12L * 1024 * 1024, 32L * 1024 * 1024)
        appContext.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) clearAll()
                else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) evictTo(budgetBytes / 2)
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            override fun onLowMemory() = clearAll()
        })
    }

    private fun key(documentId: String, pageIndex: Int) = "$documentId:$pageIndex"

    fun get(documentId: String, pageIndex: Int): CachedPage? = synchronized(lock) {
        pages[key(documentId, pageIndex)]
    }

    fun peek(documentId: String, pageIndex: Int): CachedPage? = get(documentId, pageIndex)

    fun bytesHeld(): Long = synchronized(lock) { bytesHeld }
    fun retainedCount(): Int = synchronized(lock) { pages.size }

    /**
     * Returns a cached render at [widthPx] or wider, or rasterises the page through the
     * shared PDF engine and coordinator. Never loads the whole document.
     */
    suspend fun load(
        handle: PdfHandle,
        pageIndex: Int,
        pageAspect: Float,
        widthPx: Int,
        priority: Priority,
    ): CachedPage? {
        if (pageIndex < 0 || pageIndex >= handle.pageCount) return null
        val targetWidth = widthPx.coerceIn(128, 2048)
        get(handle.documentId, pageIndex)?.let { existing ->
            if (existing.widthPx >= targetWidth) return existing
        }
        return try {
            val aspect = pageAspect.coerceIn(0.2f, 8f)
            val w = targetWidth
            val h = (w * aspect).roundToInt().coerceIn(1, 4096)
            val bitmap = coordinator.run(priority, ProcessingLane.RENDER) {
                PerformanceMetrics.timedSuspend("spatial_page_render_ms") {
                    engine.renderPage(handle, PdfRenderRequest(pageIndex, PageRect.FULL, w, h))
                }
            }
            val bytes = bitmap.allocationByteCount.toLong().coerceAtLeast((w * h * 4L))
            val cached = CachedPage(handle.documentId, pageIndex, w, bitmap, versionCounter.incrementAndGet(), bytes)
            put(cached)
            PerformanceMetrics.increment("spatial_pages_rendered")
            cached
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PerformanceMetrics.increment("spatial_page_render_failures")
            null
        }
    }

    private fun put(page: CachedPage) {
        synchronized(lock) {
            val k = key(page.documentId, page.pageIndex)
            val old = pages.remove(k)
            if (old != null) bytesHeld -= old.bytes
            pages[k] = page
            bytesHeld += page.bytes
            // Evict least-recently-used pages until within budget, but never evict the page just inserted.
            val iterator = pages.entries.iterator()
            while (bytesHeld > budgetBytes && iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key == k) continue
                bytesHeld -= entry.value.bytes
                iterator.remove()
            }
        }
    }

    private fun evictTo(targetBytes: Long) {
        synchronized(lock) {
            val iterator = pages.entries.iterator()
            while (bytesHeld > targetBytes && iterator.hasNext()) {
                val entry = iterator.next()
                bytesHeld -= entry.value.bytes
                iterator.remove()
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            pages.clear()
            bytesHeld = 0L
        }
    }

    fun clearDocument(documentId: String) {
        synchronized(lock) {
            val prefix = "$documentId:"
            val iterator = pages.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key.startsWith(prefix)) {
                    bytesHeld -= entry.value.bytes
                    iterator.remove()
                }
            }
        }
    }

    fun dropExcept(documentId: String, keepPages: Set<Int>) {
        synchronized(lock) {
            val prefix = "$documentId:"
            val keepKeys = keepPages.map { key(documentId, it) }.toSet()
            val iterator = pages.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key.startsWith(prefix) && entry.key !in keepKeys) {
                    bytesHeld -= entry.value.bytes
                    iterator.remove()
                }
            }
        }
    }
}
