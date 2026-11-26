package com.taskwork.phone.capture

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ContentChangeAwaiterTest {

    private class FakeClock(var now: Long = 1_000)

    private suspend fun await(
        before: Long,
        clock: FakeClock,
        signatures: List<Long>,
        cancelled: Boolean = false
    ): ContentChangeReport {
        var index = 0
        return ContentChangeAwaiter.awaitChange(
            beforeSignature = before,
            policy = ContentChangePolicy(pollIntervalMs = 40, maxWaitMs = 600),
            observeSignature = {
                signatures[minOf(index++, signatures.lastIndex)]
            },
            now = { clock.now },
            isCancelled = { cancelled },
            pause = { ms -> clock.now += ms }
        )
    }

    @Test
    fun immediateChangeReturnsWithoutWaiting() = runTest {
        val clock = FakeClock()
        val report = await(before = 10, clock = clock, signatures = listOf(11))
        assertEquals(ContentChangeOutcome.CHANGED, report.outcome)
        assertEquals(1, report.polls)
        assertEquals(0, report.elapsedMs)
        assertEquals(1_000, clock.now)
    }

    @Test
    fun waitsUntilLaterPollSeesChange() = runTest {
        val clock = FakeClock()
        val report = await(before = 10, clock = clock, signatures = listOf(10, 10, 11))
        assertEquals(ContentChangeOutcome.CHANGED, report.outcome)
        assertEquals(3, report.polls)
        assertEquals(80, report.elapsedMs)
        assertEquals(1_080, clock.now)
    }

    @Test
    fun unchangedContentStopsAtHardCap() = runTest {
        val clock = FakeClock()
        val report = await(before = 10, clock = clock, signatures = listOf(10))
        assertEquals(ContentChangeOutcome.UNCHANGED, report.outcome)
        assertEquals(600, report.elapsedMs)
        assertEquals(1_600, clock.now)
    }

    @Test
    fun cancellationReturnsBeforeFirstCapture() = runTest {
        val clock = FakeClock()
        val report = await(
            before = 10, clock = clock, signatures = listOf(10), cancelled = true
        )
        assertEquals(ContentChangeOutcome.CANCELLED, report.outcome)
        assertEquals(0, report.polls)
        assertEquals(1_000, clock.now)
    }
}
