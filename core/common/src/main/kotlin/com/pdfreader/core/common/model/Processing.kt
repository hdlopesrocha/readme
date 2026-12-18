package com.pdfreader.core.common.model

import kotlinx.coroutines.flow.StateFlow

/** Base task priorities (lower level = more urgent). */
enum class Priority(val level: Int) {
    /** Visible PDF page tile rendering. */
    P0(0),
    /** Current page text extraction; current TTS chunk synthesis. */
    P1(1),
    /** Upcoming TTS chunks; OCR of pages needed by playback. */
    P2(2),
    /** Adjacent page prefetch rendering. */
    P3(3),
    /** Full-text indexing of other documents; remaining OCR pages. */
    P4(4),
    /** Thumbnail generation. */
    P5(5),
}

/** Independent execution lanes with fixed concurrency limits. */
enum class ProcessingLane(val maxConcurrency: Int) {
    RENDER(2),
    TEXT(2),
    OCR(1),
    TTS(1),
    INDEX(1),
    IO(4),
}

enum class UserActivity { IDLE, VIEWING_PAGE, TTS_PLAYBACK, SEARCHING }

data class CoordinatorStats(
    val pending: Map<ProcessingLane, Int>,
    val running: Map<ProcessingLane, Int>,
    val rejected: Long,
)

/**
 * Central coordinator for expensive background work. Every subsystem submits work through
 * [run]; the coordinator enforces per-lane concurrency limits, a bounded global wait queue
 * and dynamic priority re-evaluation driven by the current [UserActivity].
 */
interface ProcessingCoordinator {
    val activity: StateFlow<UserActivity>

    fun setActivity(activity: UserActivity)

    /** Runs [block] on [lane] at [priority], suspending until admitted. */
    suspend fun <T> run(priority: Priority, lane: ProcessingLane, block: suspend () -> T): T

    /** Effective priority of work at [base] on [lane] under the current activity. */
    fun effectivePriority(base: Priority, lane: ProcessingLane): Int

    fun stats(): CoordinatorStats
}

class QueueOverflowException(message: String) : RuntimeException(message)
