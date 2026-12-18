package com.pdfreader.core.pdfengine.tiles

/**
 * Size-bounded, access-ordered LRU cache. Pure Kotlin and thread-safe, so eviction and
 * trimming are unit-testable without Android.
 */
class LruCache<K, V>(
    private val maxSizeBytes: Long,
    private val sizeOf: (K, V) -> Long,
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var currentSize = 0L

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun contains(key: K): Boolean = map.containsKey(key)

    @Synchronized
    fun sizeBytes(): Long = currentSize

    @Synchronized
    fun count(): Int = map.size

    @Synchronized
    fun maxSizeBytes(): Long = maxSizeBytes

    /** Inserts or replaces [key]. Returns the entries evicted to respect the size bound. */
    @Synchronized
    fun put(key: K, value: V): List<Pair<K, V>> {
        val newSize = sizeOf(key, value).coerceAtLeast(0L)
        if (newSize > maxSizeBytes) return emptyList()
        map.remove(key)?.let { currentSize -= sizeOf(key, it) }
        map[key] = value
        currentSize += newSize
        return evictToLocked(maxSizeBytes)
    }

    @Synchronized
    fun remove(key: K): V? {
        val removed = map.remove(key) ?: return null
        currentSize -= sizeOf(key, removed)
        return removed
    }

    @Synchronized
    fun clear(): List<Pair<K, V>> {
        val all = map.entries.map { it.key to it.value }
        map.clear()
        currentSize = 0L
        return all
    }

    @Synchronized
    fun removeWhere(predicate: (K) -> Boolean): List<Pair<K, V>> {
        val removed = ArrayList<Pair<K, V>>()
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (predicate(entry.key)) {
                iterator.remove()
                currentSize -= sizeOf(entry.key, entry.value)
                removed.add(entry.key to entry.value)
            }
        }
        return removed
    }

    /** Evicts least-recently-used entries until the total size is at most [targetBytes]. */
    @Synchronized
    fun evictTo(targetBytes: Long): List<Pair<K, V>> = evictToLocked(targetBytes.coerceAtLeast(0L))

    private fun evictToLocked(targetBytes: Long): List<Pair<K, V>> {
        val evicted = ArrayList<Pair<K, V>>()
        val iterator = map.entries.iterator()
        while (currentSize > targetBytes && iterator.hasNext()) {
            val entry = iterator.next()
            iterator.remove()
            currentSize -= sizeOf(entry.key, entry.value)
            evicted.add(entry.key to entry.value)
        }
        return evicted
    }
}
