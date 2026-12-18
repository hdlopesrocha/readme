package com.pdfreader.core.common.metrics

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight in-process metrics registry. Counters and timings are aggregated without
 * retaining per-event samples. Used by the viewer, tile renderer and TTS pipeline and
 * displayed in the diagnostics section for real device measurements.
 */
object PerformanceMetrics {

    data class TimerStat(
        val count: Long,
        val totalNanos: Long,
        val minNanos: Long,
        val maxNanos: Long,
        val lastNanos: Long,
    ) {
        val avgNanos: Long get() = if (count > 0) totalNanos / count else 0L
        val avgMs: Double get() = avgNanos / 1_000_000.0
        val maxMs: Double get() = maxNanos / 1_000_000.0
        val lastMs: Double get() = lastNanos / 1_000_000.0
    }

    private class Accumulator {
        var count = 0L
        var total = 0L
        var min = Long.MAX_VALUE
        var max = Long.MIN_VALUE
        var last = 0L
    }

    private val lock = Any()
    private val timers = HashMap<String, Accumulator>()
    private val counters = ConcurrentHashMap<String, AtomicLong>()

    fun record(name: String, nanos: Long) {
        val n = nanos.coerceAtLeast(0)
        synchronized(lock) {
            val acc = timers.getOrPut(name) { Accumulator() }
            acc.count++
            acc.total += n
            if (n < acc.min) acc.min = n
            if (n > acc.max) acc.max = n
            acc.last = n
        }
    }

    inline fun <T> timed(name: String, block: () -> T): T {
        val start = System.nanoTime()
        try {
            return block()
        } finally {
            record(name, System.nanoTime() - start)
        }
    }

    suspend inline fun <T> timedSuspend(name: String, crossinline block: suspend () -> T): T {
        val start = System.nanoTime()
        try {
            return block()
        } finally {
            record(name, System.nanoTime() - start)
        }
    }

    fun increment(name: String, delta: Long = 1L) {
        counters.computeIfAbsent(name) { AtomicLong(0) }.addAndGet(delta)
    }

    fun counter(name: String): Long = counters[name]?.get() ?: 0L

    fun timer(name: String): TimerStat? = synchronized(lock) {
        timers[name]?.let { TimerStat(it.count, it.total, it.min, it.max, it.last) }
    }

    fun allTimers(): Map<String, TimerStat> = synchronized(lock) {
        timers.mapValues { TimerStat(it.value.count, it.value.total, it.value.min, it.value.max, it.value.last) }
    }

    fun allCounters(): Map<String, Long> = counters.mapValues { it.value.get() }

    /** Flat key/value snapshot for diagnostics display. */
    fun snapshot(): Map<String, String> {
        val out = sortedMapOf<String, String>()
        for ((name, stat) in allTimers()) {
            val unit = if (name.contains("bytes")) "B" else "ms"
            val avg = if (unit == "B") stat.avgNanos.toDouble() else stat.avgMs
            val max = if (unit == "B") stat.maxNanos.toDouble() else stat.maxMs
            out["$name.count"] = stat.count.toString()
            out["$name.avg"] = String.format(Locale.US, "%.1f %s", avg, unit)
            out["$name.max"] = String.format(Locale.US, "%.1f %s", max, unit)
        }
        for ((name, value) in allCounters()) out[name] = value.toString()
        return out
    }

    fun reset() {
        synchronized(lock) { timers.clear() }
        counters.clear()
    }
}
