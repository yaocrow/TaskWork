package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeworkBudgetPolicyTest {

    @Test
    fun stockBudgetIsExtendedForHomeworkTasks() {
        val effective = HomeworkBudgetPolicy.effective(
            "打开雨课堂，把今天的作业做完",
            TaskLimits.FALLBACK
        )

        assertEquals(HomeworkBudgetPolicy.HOMEWORK_MAX_STEPS, effective.maxSteps)
        assertEquals(HomeworkBudgetPolicy.HOMEWORK_MAX_API_REQUESTS, effective.maxApiRequests)
        assertEquals(HomeworkBudgetPolicy.HOMEWORK_MAX_RUN_MS, effective.maxRunMs)
    }

    @Test
    fun englishHomeworkWordingIsRecognized() {
        assertTrue(HomeworkBudgetPolicy.looksLikeHomeworkTask("Finish the math homework"))
        assertTrue(HomeworkBudgetPolicy.looksLikeHomeworkTask("Do the quiz worksheet"))
        assertFalse(HomeworkBudgetPolicy.looksLikeHomeworkTask("Open Settings and turn on Wi-Fi"))
    }

    @Test
    fun navigationTaskKeepsStockBudget() {
        val effective = HomeworkBudgetPolicy.effective(
            "打开设置，打开 Wi-Fi",
            TaskLimits.FALLBACK
        )

        assertEquals(TaskLimits.FALLBACK, effective)
    }

    @Test
    fun userConfiguredBudgetIsNeverOverridden() {
        val custom = TaskLimits(maxSteps = 120, maxApiRequests = 140, maxRunMs = 900_000L)
        val effective = HomeworkBudgetPolicy.effective("完成作业", custom)

        assertEquals(custom, effective)
    }

    @Test
    fun lowerUserBudgetIsNotRaised() {
        val custom = TaskLimits(maxSteps = 30, maxApiRequests = 40, maxRunMs = 300_000L)
        val effective = HomeworkBudgetPolicy.effective("完成作业", custom)

        assertEquals(custom, effective)
    }

    @Test
    fun alreadyExtendedBudgetIsStable() {
        val extended = TaskLimits(
            maxSteps = HomeworkBudgetPolicy.HOMEWORK_MAX_STEPS,
            maxApiRequests = HomeworkBudgetPolicy.HOMEWORK_MAX_API_REQUESTS,
            maxRunMs = HomeworkBudgetPolicy.HOMEWORK_MAX_RUN_MS
        )
        val effective = HomeworkBudgetPolicy.effective("完成作业", extended)

        assertEquals(extended, effective)
    }
}