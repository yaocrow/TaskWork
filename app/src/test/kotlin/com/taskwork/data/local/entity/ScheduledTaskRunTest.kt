package com.taskwork.data.local.entity

import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduledTaskRunTest {

    private fun run(
        startedAt: Long = 1_000L,
        finishedAt: Long = 61_000L
    ) = ScheduledTaskRunEntity(
        taskId = 7L,
        triggerAt = 0L,
        startedAt = startedAt,
        finishedAt = finishedAt,
        status = ScheduledTaskStatus.SUCCEEDED.name
    )

    @Test
    fun durationIsMeasuredFromStartToFinish() {
        assertEquals(60_000L, run().durationMs)
    }

    @Test
    fun outOfOrderTimestampsNeverProduceNegativeDuration() {
        assertEquals(0L, run(startedAt = 61_000L, finishedAt = 1_000L).durationMs)
    }

    @Test
    fun unknownStatusFallsBackToScheduled() {
        assertEquals(
            ScheduledTaskStatus.SCHEDULED,
            run().copy(status = "BROKEN").lifecycle
        )
    }
}
