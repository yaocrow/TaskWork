package com.taskwork.agent

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSlotTest {

    @Test
    fun veryFastRunEmitsStartBeforeFinish() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = CopyOnWriteArrayList<Boolean>()
            val slot = RunSlot(scope) { events += it }
            val finished = CompletableDeferred<Unit>()

            assertTrue(slot.start(1L, {}) {
                slot.finish(1L)
                finished.complete(Unit)
            })

            withTimeout(2_000) { finished.await() }
            assertEquals(listOf(true, false), events)
            assertFalse(slot.isRunning)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun staleFinishCannotClearOrStopTheNextRun() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val events = CopyOnWriteArrayList<Boolean>()
            val slot = RunSlot(scope) { events += it }
            val releaseFirst = CompletableDeferred<Unit>()
            val releaseSecond = CompletableDeferred<Unit>()
            val firstDone = CompletableDeferred<Unit>()
            val secondDone = CompletableDeferred<Unit>()

            assertTrue(slot.start(1L, {}) {
                releaseFirst.await()
                slot.finish(1L)
                firstDone.complete(Unit)
            })
            // Simulate the first owner finishing its state persistence before the next start.
            assertTrue(slot.finish(1L))
            assertTrue(slot.start(2L, {}) {
                releaseSecond.await()
                slot.finish(2L)
                secondDone.complete(Unit)
            })
            assertTrue(slot.attachControl(2L, RunControl()))

            // A delayed cleanup from run 1 must not clear run 2 or emit a false notification.
            assertFalse(slot.finish(1L))
            assertTrue(slot.isRunning)
            assertEquals(listOf(true, false, true), events)

            releaseFirst.complete(Unit)
            releaseSecond.complete(Unit)
            withTimeout(2_000) {
                firstDone.await()
                secondDone.await()
            }
            assertEquals(listOf(true, false, true, false), events)
            assertFalse(slot.isRunning)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun activeRunRejectsAnotherOwner() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val slot = RunSlot(scope) {}
            val release = CompletableDeferred<Unit>()
            val done = CompletableDeferred<Unit>()
            assertTrue(slot.start(1L, {}) {
                release.await()
                slot.finish(1L)
                done.complete(Unit)
            })

            assertFalse(slot.start(2L, {}) {})
            assertTrue(slot.isRunning)

            release.complete(Unit)
            withTimeout(2_000) { done.await() }
        } finally {
            scope.cancel()
        }
    }
}
