package com.pdfreader.core.common.processing

import com.pdfreader.core.common.model.CoordinatorStats
import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingCoordinator
import com.pdfreader.core.common.model.ProcessingLane
import com.pdfreader.core.common.model.QueueOverflowException
import com.pdfreader.core.common.model.UserActivity
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Default effective-priority mapping. Lower numbers are more urgent (0 = most urgent).
 * Effective priority is always derived from the current activity at dequeue time, so a
 * change of activity immediately reorders work that is already waiting.
 */
fun defaultActivityBoost(base: Priority, lane: ProcessingLane, activity: UserActivity): Int {
    val b = base.level
    return when (activity) {
        UserActivity.IDLE -> b
        UserActivity.VIEWING_PAGE -> when (lane) {
            ProcessingLane.RENDER, ProcessingLane.TEXT -> (b - 2).coerceAtLeast(0)
            ProcessingLane.INDEX, ProcessingLane.OCR -> (b + 1).coerceAtMost(6)
            ProcessingLane.TTS, ProcessingLane.IO -> b
        }
        UserActivity.TTS_PLAYBACK -> when (lane) {
            ProcessingLane.TTS -> (b - 1).coerceAtLeast(0)
            ProcessingLane.OCR, ProcessingLane.TEXT -> if (b >= 2) b - 1 else b
            ProcessingLane.INDEX -> (b + 2).coerceAtMost(6)
            ProcessingLane.RENDER -> if (b >= 3) (b + 1).coerceAtMost(6) else b
            ProcessingLane.IO -> b
        }
        UserActivity.SEARCHING -> when (lane) {
            ProcessingLane.TEXT, ProcessingLane.INDEX -> (b - 1).coerceAtLeast(0)
            ProcessingLane.RENDER -> if (b >= 3) (b + 1).coerceAtMost(6) else b
            else -> b
        }
    }
}

/**
 * Priority-aware, lane-partitioned scheduling coordinator.
 *
 * - Each lane has a fixed concurrency limit; a permit is held for the duration of a task.
 * - Waiting tasks live in a bounded global queue (default 256). Overflow fails fast with
 *   [QueueOverflowException] instead of blocking or buffering without limit.
 * - When a permit is released, the waiter with the lowest *current* effective priority is
 *   admitted; ties are broken by arrival order (FIFO within a priority).
 * - Cancelling a waiting coroutine removes it from the queue. Cancellation racing with
 *   admission hands the already-transferred permit back to the lane.
 */
class PriorityProcessingCoordinator(
    private val maxQueueSize: Int = 256,
    private val priorityProvider: (Priority, ProcessingLane, UserActivity) -> Int = ::defaultActivityBoost,
) : ProcessingCoordinator {

    private class Waiter(
        val basePriority: Priority,
        val lane: ProcessingLane,
        val seq: Long,
        val continuation: CancellableContinuation<Unit>,
        val priorityProvider: (Priority, ProcessingLane, UserActivity) -> Int,
        val activity: () -> UserActivity,
    ) {
        var selected: Boolean = false
        fun effective(): Int = priorityProvider(basePriority, lane, activity())
    }

    private class LaneState {
        val waiters = ArrayList<Waiter>()
        var running: Int = 0
    }

    private val lock = Any()
    private val lanes: Map<ProcessingLane, LaneState> = ProcessingLane.entries.associateWith { LaneState() }
    private val sequence = AtomicLong(0)
    private val rejected = AtomicLong(0)
    private var totalPending = 0

    private val _activity = MutableStateFlow(UserActivity.IDLE)
    override val activity: StateFlow<UserActivity> = _activity.asStateFlow()

    override fun setActivity(activity: UserActivity) {
        _activity.value = activity
    }

    override fun effectivePriority(base: Priority, lane: ProcessingLane): Int =
        priorityProvider(base, lane, _activity.value)

    override suspend fun <T> run(priority: Priority, lane: ProcessingLane, block: suspend () -> T): T {
        acquire(priority, lane)
        try {
            return block()
        } finally {
            release(lane)
        }
    }

    private suspend fun acquire(priority: Priority, lane: ProcessingLane) {
        var admittedWaiter: Waiter? = null
        try {
            suspendCancellableCoroutine<Unit> { cont ->
                val waiter = Waiter(
                    basePriority = priority,
                    lane = lane,
                    seq = sequence.incrementAndGet(),
                    continuation = cont,
                    priorityProvider = priorityProvider,
                    activity = { _activity.value },
                )
                admittedWaiter = waiter
                var admittedNow = false
                var overflow = false
                synchronized(lock) {
                    val state = lanes.getValue(lane)
                    if (state.running < lane.maxConcurrency) {
                        state.running++
                        admittedNow = true
                    } else if (totalPending >= maxQueueSize) {
                        overflow = true
                    } else {
                        totalPending++
                        state.waiters.add(waiter)
                        cont.invokeOnCancellation {
                            synchronized(lock) {
                                if (state.waiters.remove(waiter)) totalPending--
                            }
                        }
                    }
                }
                when {
                    overflow -> cont.resumeWithException(
                        QueueOverflowException("Processing queue full ($maxQueueSize pending) for lane $lane"),
                    )
                    admittedNow -> cont.resume(Unit)
                }
            }
        } catch (e: QueueOverflowException) {
            rejected.incrementAndGet()
            throw e
        } catch (e: CancellationException) {
            // If the permit was transferred to us concurrently with cancellation, hand it back.
            val waiter = admittedWaiter
            var wasSelected = false
            if (waiter != null) {
                synchronized(lock) { wasSelected = waiter.selected }
            }
            if (wasSelected) release(lane)
            throw e
        }
    }

    private fun release(lane: ProcessingLane) {
        var next: Waiter? = null
        synchronized(lock) {
            val state = lanes.getValue(lane)
            val best = state.waiters.minWithOrNull(
                compareBy<Waiter> { it.effective() }.thenBy { it.seq },
            )
            if (best != null) {
                state.waiters.remove(best)
                totalPending--
                best.selected = true
                // Permit is transferred: `running` stays unchanged.
                next = best
            } else {
                state.running--
            }
        }
        next?.continuation?.resume(Unit)
    }

    override fun stats(): CoordinatorStats = synchronized(lock) {
        CoordinatorStats(
            pending = lanes.mapValues { it.value.waiters.size },
            running = lanes.mapValues { it.value.running },
            rejected = rejected.get(),
        )
    }
}
