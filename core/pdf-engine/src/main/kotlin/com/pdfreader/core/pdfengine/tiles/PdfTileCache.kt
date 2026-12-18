package com.pdfreader.core.pdfengine.tiles

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import com.pdfreader.core.common.metrics.PerformanceMetrics
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Three-tier bitmap cache:
 *  - L1: tiles of the currently visible page(s)
 *  - L2: tiles of adjacent / prefetched pages
 *  - L3: low-resolution page previews and thumbnails held in memory
 *
 * Total memory is bounded from the heap class of the device (never more than 64 MB and
 * never less than 16 MB). The cache listens to [ComponentCallbacks2.onTrimMemory] and sheds
 * tiers according to the pressure level. Persistent thumbnails live on disk outside this
 * class (see ThumbnailStore).
 */
@Singleton
class PdfTileCache @Inject constructor(
    @ApplicationContext context: Context,
) {
    data class CacheStats(
        val l1Bytes: Long,
        val l2Bytes: Long,
        val previewBytes: Long,
        val l1Hits: Long,
        val l2Hits: Long,
        val misses: Long,
    ) {
        val totalBytes: Long get() = l1Bytes + l2Bytes + previewBytes
        val hitRate: Float
            get() {
                val lookups = l1Hits + l2Hits + misses
                return if (lookups == 0L) 0f else (l1Hits + l2Hits).toFloat() / lookups
            }
    }

    private val appContext = context.applicationContext
    val totalBudgetBytes: Long = defaultBudgetBytes(appContext)
    private val l1Budget: Long = (totalBudgetBytes * 0.4).toLong()
    private val l2Budget: Long = totalBudgetBytes - l1Budget
    val previewBudgetBytes: Long = (totalBudgetBytes / 8).coerceIn(4L * 1024 * 1024, 8L * 1024 * 1024)

    private val bitmapSize: (Any, Bitmap) -> Long = { _, b -> b.allocationByteCount.toLong() }
    private val l1 = LruCache<TileKey, Bitmap>(l1Budget) { k, b -> bitmapSize(k, b) }
    private val l2 = LruCache<TileKey, Bitmap>(l2Budget) { k, b -> bitmapSize(k, b) }
    private val previews = LruCache<String, Bitmap>(previewBudgetBytes) { k, b -> bitmapSize(k, b) }

    init {
        appContext.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                this@PdfTileCache.onTrimMemory(level)
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            override fun onLowMemory() {
                clearAllTiers()
            }
        })
    }

    /** Returns a cached tile, promoting L2 hits into L1. */
    fun get(key: TileKey): Bitmap? {
        l1.get(key)?.let {
            PerformanceMetrics.increment(METRIC_L1_HITS)
            return it
        }
        val fromL2 = l2.remove(key)
        if (fromL2 != null) {
            PerformanceMetrics.increment(METRIC_L2_HITS)
            val evicted = l1.put(key, fromL2)
            for ((k, v) in evicted) {
                if (k != key && !l1.contains(k)) l2.put(k, v)
            }
            if (!l1.contains(key)) l2.put(key, fromL2)
            return fromL2
        }
        PerformanceMetrics.increment(METRIC_MISSES)
        return null
    }

    fun peek(key: TileKey): Boolean = l1.contains(key) || l2.contains(key)

    fun putVisible(key: TileKey, bitmap: Bitmap) {
        if (l1.contains(key)) return
        l2.remove(key)
        val evicted = l1.put(key, bitmap)
        for ((k, v) in evicted) {
            if (k != key && !l1.contains(k)) l2.put(k, v)
        }
        if (!l1.contains(key) && !l2.contains(key)) l2.put(key, bitmap)
    }

    fun putAdjacent(key: TileKey, bitmap: Bitmap) {
        if (l1.contains(key)) return
        l2.put(key, bitmap)
    }

    fun removeTile(key: TileKey) {
        l1.remove(key)
        l2.remove(key)
    }

    fun clearDocument(documentId: String) {
        l1.removeWhere { it.documentId == documentId }
        l2.removeWhere { it.documentId == documentId }
        previews.removeWhere { it.startsWith("preview:$documentId:") }
    }

    fun getPreview(key: String): Bitmap? = previews.get(key)

    fun putPreview(key: String, bitmap: Bitmap) {
        previews.put(key, bitmap)
    }

    /** Reacts to Android memory-pressure callbacks. */
    fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> clearAllTiers()
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                l2.clear()
                previews.clear()
                l1.evictTo(l1Budget / 2)
            }
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                l2.clear()
                previews.clear()
            }
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> {
                l2.evictTo(l2Budget / 2)
            }
        }
    }

    private fun clearAllTiers() {
        l1.clear()
        l2.clear()
        previews.clear()
    }

    fun stats(): CacheStats = CacheStats(
        l1Bytes = l1.sizeBytes(),
        l2Bytes = l2.sizeBytes(),
        previewBytes = previews.sizeBytes(),
        l1Hits = PerformanceMetrics.counter(METRIC_L1_HITS),
        l2Hits = PerformanceMetrics.counter(METRIC_L2_HITS),
        misses = PerformanceMetrics.counter(METRIC_MISSES),
    )

    companion object {
        private const val METRIC_L1_HITS = "tile_cache_l1_hits"
        private const val METRIC_L2_HITS = "tile_cache_l2_hits"
        private const val METRIC_MISSES = "tile_cache_misses"

        fun defaultBudgetBytes(context: Context): Long {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val heapBytes = (am?.memoryClass ?: 128).toLong() * 1024L * 1024L
            return (heapBytes / 8).coerceIn(16L * 1024 * 1024, 64L * 1024 * 1024)
        }
    }
}
