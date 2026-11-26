package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TaskLimitsTest {

    @Test
    fun defaultRunBudgetIsTenMinutes() {
        val limits = TaskLimits(maxSteps = 30, maxApiRequests = 30)
        assertEquals(600_000L, limits.maxRunMs)
        assertEquals(TaskLimits.DEFAULT_MAX_RUN_MS, TaskLimits.FALLBACK.maxRunMs)
    }

    @Test
    fun fallbackBudgetCoversLongMultiStepTasks() {
        assertEquals(50, TaskLimits.FALLBACK.maxSteps)
        assertEquals(60, TaskLimits.FALLBACK.maxApiRequests)
    }

    @Test
    fun rejectsRunBudgetBelowOneMinute() {
        assertThrows(IllegalArgumentException::class.java) {
            TaskLimits(maxSteps = 30, maxApiRequests = 30, maxRunMs = 30_000L)
        }
    }

    @Test
    fun keepsExplicitRunBudget() {
        val limits = TaskLimits(maxSteps = 30, maxApiRequests = 30, maxRunMs = 900_000L)
        assertEquals(900_000L, limits.maxRunMs)
    }
}
