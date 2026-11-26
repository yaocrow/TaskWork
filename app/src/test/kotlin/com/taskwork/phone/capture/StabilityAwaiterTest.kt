package com.taskwork.phone.capture

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class StabilityAwaiterTest {

    private class FakeClock(
        var now: Long,
        var eventAt: Long = 0L,
        var version: Long = 0L
    ) {
        fun emit(at: Long = now) {
            eventAt = at
            version++
        }
    }

    private suspend fun await(
        policy: StabilityPolicy,
        clock: FakeClock,
        cancelled: Boolean = false,
        onPause: (FakeClock) -> Unit = {}
    ): StabilityOutcome = StabilityAwaiter.awaitStable(
        policy = policy,
        now = { clock.now },
        lastEventAt = { clock.eventAt },
        eventVersion = { clock.version },
        isCancelled = { cancelled },
        pause = { ms ->
            clock.now += ms
            onPause(clock)
        }
    )

    private val quiet = StabilityPolicy(
        pollIntervalMs = 30,
        quietMs = 150,
        maxWaitMs = 800
    )

    @Test
    fun oldEventReturnsWithoutWaiting() = runTest {
        val clock = FakeClock(now = 1_000, eventAt = 700)
        assertEquals(StabilityOutcome.STABLE, await(quiet, clock))
        assertEquals(1_000, clock.now)
    }

    @Test
    fun eventAtStartWaitsFullQuietWindow() = runTest {
        val clock = FakeClock(now = 1_000, eventAt = 1_000)
        assertEquals(StabilityOutcome.STABLE, await(quiet, clock))
        assertEquals(1_150, clock.now)
    }

    @Test
    fun newEventsResetTheQuietWindow() = runTest {
        val clock = FakeClock(now = 1_000, eventAt = 1_000)
        val outcome = await(quiet, clock, onPause = { c ->
            if (c.now == 1_060L || c.now == 1_120L) c.emit()
        })
        assertEquals(StabilityOutcome.STABLE, outcome)
        assertEquals(1_270, clock.now)
    }

    @Test
    fun sameMillisecondRevisionStillResetsWindow() = runTest {
        val clock = FakeClock(now = 1_000, eventAt = 1_000)
        val outcome = await(quiet, clock, onPause = { c ->
            if (c.now == 1_030L) c.emit(at = 1_000)
        })
        assertEquals(StabilityOutcome.STABLE, outcome)
        assertEquals(1_180, clock.now)
    }

    @Test
    fun continuousEventsHitHardCap() = runTest {
        val clock = FakeClock(now = 1_000)
        val outcome = await(quiet, clock, onPause = { it.emit() })
        assertEquals(StabilityOutcome.TIMEOUT, outcome)
        assertEquals(1_800, clock.now)
    }

    @Test
    fun minWaitAllowsFirstTransitionEventToArrive() = runTest {
        val policy = StabilityPolicy(
            pollIntervalMs = 30,
            quietMs = 120,
            maxWaitMs = 800,
            minWaitMs = 60
        )
        val clock = FakeClock(now = 1_000, eventAt = 700)
        assertEquals(StabilityOutcome.STABLE, await(policy, clock))
        assertEquals(1_060, clock.now)
    }

    @Test
    fun noEventEverUsesStartAsAnchor() = runTest {
        val clock = FakeClock(now = 1_000)
        assertEquals(StabilityOutcome.STABLE, await(quiet, clock))
        assertEquals(1_150, clock.now)
    }

    @Test
    fun cancellationReturnsImmediately() = runTest {
        val clock = FakeClock(now = 1_000)
        assertEquals(StabilityOutcome.CANCELLED, await(quiet, clock, cancelled = true))
        assertEquals(1_000, clock.now)
    }
}
