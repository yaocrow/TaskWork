package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskTimelineTest {

    @Test
    fun eventsOfTheSameStepAreMergedInOrder() {
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Observed(1, "com.example", 12, false, ocrMs = 40, ocrLines = 6, ocrChars = 88),
                AgentEvent.Decision(1, "先定位输入框", "点击 搜索框"),
                AgentEvent.Checkpoint(1, "提交答案", "com.example"),
                AgentEvent.Outcome(1, true, "已执行 1 个动作：点击 搜索框", 120, 900, 35, 2048)
            )
        )

        assertEquals(1, plan.steps.size)
        val step = plan.steps.single()
        assertEquals(1, step.stepNo)
        assertEquals("点击 搜索框", step.actionLabel)
        assertEquals("先定位输入框", step.thought)
        assertEquals(TaskStepStatus.DONE, step.status)
        assertEquals(120L, step.observeMs)
        assertEquals(900L, step.modelMs)
        assertEquals(35L, step.executeMs)
        assertEquals(2048, step.visionBytes)
        assertTrue(step.checkpoint)
        assertTrue(step.ocrText.contains("6 行"))
        assertTrue(step.timingText.contains("模型"))
        assertEquals(1, plan.doneCount)
        assertEquals(0, plan.failedCount)
    }

    @Test
    fun failedStepsAreCountedAndTotalsAggregate() {
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Observed(1, "a", 3, true),
                AgentEvent.Outcome(1, true, "ok", 10, 200, 20, 0),
                AgentEvent.Observed(2, "a", 3, false),
                AgentEvent.Outcome(2, false, "元素不存在", 15, 300, 0, 0)
            )
        )

        assertEquals(2, plan.steps.size)
        assertEquals(TaskStepStatus.DONE, plan.steps[0].status)
        assertEquals(TaskStepStatus.FAILED, plan.steps[1].status)
        assertEquals(1, plan.doneCount)
        assertEquals(1, plan.failedCount)
        assertEquals(25L, plan.observeMs)
        assertEquals(500L, plan.modelMs)
        assertEquals(20L, plan.executeMs)
        assertEquals(2, plan.lastStepNo)
    }

    @Test
    fun stepsAreSortedEvenWhenEventsArriveOutOfOrder() {
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Outcome(2, true, "ok"),
                AgentEvent.Decision(1, null, "读取屏幕")
            )
        )
        assertEquals(listOf(1, 2), plan.steps.map { it.stepNo })
        assertFalse(plan.steps[0].checkpoint)
    }

    @Test
    fun finishOnlyStepBecomesDoneWhenTheRunCompletes() {
        val result = AgentRunResult(true, StopReason.COMPLETED, "已完成", 2)
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Observed(1, "com.example", 8, true),
                AgentEvent.Outcome(1, true, "点击成功"),
                AgentEvent.Observed(2, "com.example", 8, false),
                AgentEvent.Decision(2, "核对完成", "完成"),
                AgentEvent.Verification(2, true, "页面一致", "t", "m"),
                AgentEvent.Ended(2, result)
            )
        )

        assertEquals(TaskStepStatus.DONE, plan.steps.last().status)
        assertEquals("完成", plan.steps.last().actionLabel)
        assertTrue(plan.completed)
    }

    @Test
    fun completedRunWithARecoveredFailureStaysCompleted() {
        val result = AgentRunResult(true, StopReason.COMPLETED, "已完成", 3)
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Outcome(1, true, "打开应用", 10, 200, 20, 0),
                AgentEvent.Outcome(2, false, "点击落空", 10, 200, 0, 0),
                AgentEvent.Outcome(3, true, "重新点击成功", 10, 200, 20, 0),
                AgentEvent.Ended(3, result)
            )
        )

        assertEquals(1, plan.failedCount)
        assertTrue(plan.completed)
    }

    @Test
    fun screenshotFallbackIsDegradedNotFailed() {
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Outcome(1, false, "截图未获取，继续使用屏幕文字", 10, 200, 0, 0)
            )
        )

        assertEquals(TaskStepStatus.DEGRADED, plan.steps.single().status)
        assertEquals(1, plan.degradedCount)
        assertEquals(0, plan.failedCount)
        assertEquals(0, plan.replannedCount)
    }

    @Test
    fun lookScreenshotFailureWordingIsDegradedNotFailed() {
        // PhoneAgent's look-only branch reports "截图未取得", not "截图未获取".
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Outcome(1, false, "截图未取得，继续使用屏幕文字", 10, 200, 0, 0)
            )
        )

        assertEquals(TaskStepStatus.DEGRADED, plan.steps.single().status)
        assertEquals(1, plan.degradedCount)
        assertEquals(0, plan.failedCount)
    }

    @Test
    fun missingBatchTargetIsReplannedNotFailed() {
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Outcome(
                    1,
                    false,
                    "第 1/1 个动作（点击 #41）失败：界面已变化，找不到批量动作的目标元素，剩余动作未执行",
                    10,
                    200,
                    0,
                    0
                )
            )
        )

        assertEquals(TaskStepStatus.REPLANNED, plan.steps.single().status)
        assertEquals(1, plan.replannedCount)
        assertEquals(0, plan.failedCount)
        assertEquals(0, plan.degradedCount)
    }

    @Test
    fun stoppedRunIsMarkedSoTheMascotDoesNotLookCalm() {
        val result = AgentRunResult(
            false, StopReason.NO_PROGRESS,
            "最近 10 步反复回到同样几个页面，没有产生新进展，已停止以免继续空转", 5
        )
        val plan = TaskTimeline.build(
            listOf(
                AgentEvent.Observed(1, "com.android.settings", 8, true),
                AgentEvent.Outcome(1, true, "点击成功"),
                AgentEvent.Ended(5, result)
            )
        )

        assertFalse(plan.completed)
        assertTrue(plan.stopped)
        assertEquals(0, plan.failedCount)
    }

    @Test
    fun persistedSummaryKeepsCountsWithoutEventRows() {
        val plan = persistedTaskSummary(
            stepTotal = 10,
            stepDone = 5,
            stepRetried = 1,
            stepDegraded = 2,
            stepFailed = 2,
            completed = true
        )

        assertNotNull(plan)
        assertEquals(10, plan!!.stepCount)
        assertEquals(5, plan.doneCount)
        assertEquals(1, plan.replannedCount)
        assertEquals(2, plan.degradedCount)
        assertEquals(2, plan.failedCount)
        assertTrue(plan.completed)
        assertTrue(plan.steps.isEmpty())
        assertEquals(10, plan.lastStepNo)
    }

    @Test
    fun legacyRecordWithoutStepTotalHasNoSavedSummary() {
        assertNull(
            persistedTaskSummary(
                stepTotal = 0,
                stepDone = 0,
                stepRetried = 0,
                stepDegraded = 0,
                stepFailed = 0,
                completed = true
            )
        )
    }

    @Test
    fun durationFormattingScalesFromMillisToSeconds() {
        assertEquals("0ms", formatDuration(0))
        assertEquals("999ms", formatDuration(999))
        assertEquals("1.5s", formatDuration(1_500))
        assertEquals("12.3s", formatDuration(12_345))
    }
}
