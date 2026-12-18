package com.pdfreader.core.common.processing

import com.pdfreader.core.common.model.Priority
import com.pdfreader.core.common.model.ProcessingLane
import com.pdfreader.core.common.model.QueueOverflowException
import com.pdfreader.core.common.model.UserActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PriorityProcessingCoordinatorTest {

    @Test
    fun `waiter with more urgent priority runs first and FIFO within same priority`() = runTest {
        val coordinator = PriorityProcessingCoordinator()
        val log = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()

        val blocker = launch {
            coordinator.run(Priority.P2, ProcessingLane.TTS) {
                started.complete(Unit)
                gate.await()
            }
        }
        started.await()

        val low1 = launch { coordinator.run(Priority.P4, ProcessingLane.TTS) { log += "P4-a" } }
        val high1 = launch { coordinator.run(Priority.P1, ProcessingLane.TTS) { log += "P1-a" } }
        val mid = launch { coordinator.run(Priority.P2, ProcessingLane.TTS) { log += "P2" } }
        val high2 = launch { coordinator.run(Priority.P1, ProcessingLane.TTS) { log += "P1-b" } }
        val low2 = launch { coordinator.run(Priority.P4, ProcessingLane.TTS) { log += "P4-b" } }
        runCurrent()
        assertEquals(5, coordinator.stats().pending[ProcessingLane.TTS])

        gate.complete(Unit)
        listOf(blocker, low1, high1, mid, high2, low2).forEach { it.join() }

        assertEquals(listOf("P1-a", "P1-b", "P2", "P4-a", "P4-b"), log)
        assertEquals(0, coordinator.stats().running[ProcessingLane.TTS])
        assertEquals(0, coordinator.stats().pending[ProcessingLane.TTS])
    }

    @Test
    fun `activity change reorders already waiting work at dequeue time`() = runTest {
        val coordinator = PriorityProcessingCoordinator(
            priorityProvider = { base, lane, activity ->
                if (activity == UserActivity.SEARCHING && base == Priority.P5) 0 else base.level
            },
        )
        val log = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val blocker = launch {
            coordinator.run(Priority.P3, ProcessingLane.INDEX) {
                started.complete(Unit)
                gate.await()
            }
        }
        started.await()
        val first = launch { coordinator.run(Priority.P3, ProcessingLane.INDEX) { log += "P3" } }
        val second = launch { coordinator.run(Priority.P5, ProcessingLane.INDEX) { log += "P5" } }
        runCurrent()
        coordinator.setActivity(UserActivity.SEARCHING)
        gate.complete(Unit)
        listOf(blocker, first, second).forEach { it.join() }
        assertEquals(listOf("P5", "P3"), log)
    }

    @Test
    fun `lane concurrency limit is enforced`() = runTest {
        val coordinator = PriorityProcessingCoordinator()
        val gate = CompletableDeferred<Unit>()
        val s1 = CompletableDeferred<Unit>()
        val s2 = CompletableDeferred<Unit>()
        val t1 = launch { coordinator.run(Priority.P0, ProcessingLane.RENDER) { s1.complete(Unit); gate.await() } }
        val t2 = launch { coordinator.run(Priority.P0, ProcessingLane.RENDER) { s2.complete(Unit); gate.await() } }
        s1.await(); s2.await()
        val t3Started = CompletableDeferred<Unit>()
        val t3 = launch { coordinator.run(Priority.P0, ProcessingLane.RENDER) { t3Started.complete(Unit) } }
        runCurrent()
        assertEquals(2, coordinator.stats().running[ProcessingLane.RENDER])
        assertEquals(1, coordinator.stats().pending[ProcessingLane.RENDER])
        assertFalse(t3Started.isCompleted)
        gate.complete(Unit)
        t3.join(); t1.join(); t2.join()
        assertTrue(t3Started.isCompleted)
        assertEquals(0, coordinator.stats().running[ProcessingLane.RENDER])
    }

    @Test
    fun `queue overflow fails fast with typed exception`() = runTest {
        val coordinator = PriorityProcessingCoordinator(maxQueueSize = 2)
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val blocker = launch { coordinator.run(Priority.P1, ProcessingLane.OCR) { started.complete(Unit); gate.await() } }
        started.await()
        val w1 = launch { coordinator.run(Priority.P2, ProcessingLane.OCR) { } }
        val w2 = launch { coordinator.run(Priority.P2, ProcessingLane.OCR) { } }
        runCurrent()
        val failure = async { runCatching { coordinator.run(Priority.P2, ProcessingLane.OCR) { } } }
        runCurrent()
        assertTrue(failure.await().exceptionOrNull() is QueueOverflowException)
        assertEquals(1L, coordinator.stats().rejected)
        assertEquals(2, coordinator.stats().pending[ProcessingLane.OCR])
        gate.complete(Unit)
        listOf(blocker, w1, w2).forEach { it.join() }
    }

    @Test
    fun `cancelling a waiting task removes it from the queue`() = runTest {
        val coordinator = PriorityProcessingCoordinator()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val blocker = launch { coordinator.run(Priority.P1, ProcessingLane.TTS) { started.complete(Unit); gate.await() } }
        started.await()
        val waiter = launch { coordinator.run(Priority.P2, ProcessingLane.TTS) { error("must not run") } }
        runCurrent()
        assertEquals(1, coordinator.stats().pending[ProcessingLane.TTS])
        waiter.cancel()
        runCurrent()
        assertEquals(0, coordinator.stats().pending[ProcessingLane.TTS])
        gate.complete(Unit)
        blocker.join()
        assertEquals(0, coordinator.stats().running[ProcessingLane.TTS])
    }

    @Test
    fun `permit is released when block throws`() = runTest {
        val coordinator = PriorityProcessingCoordinator()
        val failed = runCatching {
            coordinator.run(Priority.P0, ProcessingLane.RENDER) { throw IllegalStateException("boom") }
        }
        assertTrue(failed.isFailure)
        assertEquals(0, coordinator.stats().running[ProcessingLane.RENDER])
        val ok = coordinator.run(Priority.P0, ProcessingLane.RENDER) { 42 }
        assertEquals(42, ok)
    }

    @Test
    fun `default boost favours viewing lanes and demotes indexing during playback`() {
        assertEquals(0, defaultActivityBoost(Priority.P2, ProcessingLane.TEXT, UserActivity.VIEWING_PAGE))
        assertEquals(1, defaultActivityBoost(Priority.P3, ProcessingLane.RENDER, UserActivity.VIEWING_PAGE))
        assertEquals(6, defaultActivityBoost(Priority.P4, ProcessingLane.INDEX, UserActivity.TTS_PLAYBACK))
        assertEquals(0, defaultActivityBoost(Priority.P1, ProcessingLane.TTS, UserActivity.TTS_PLAYBACK))
        assertEquals(5, defaultActivityBoost(Priority.P4, ProcessingLane.RENDER, UserActivity.TTS_PLAYBACK))
    }
}
