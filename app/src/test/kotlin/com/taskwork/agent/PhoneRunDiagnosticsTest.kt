package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneRunDiagnosticsTest {

    private fun state(
        events: List<AgentEvent>,
        result: AgentRunResult? = null,
        isRunning: Boolean = false,
        lastSummary: String? = null
    ) = AgentRunState(
        runId = 1L,
        task = "打开微信",
        conversationId = 1L,
        providerName = "Test",
        startedAt = 0L,
        isRunning = isRunning,
        events = events,
        result = result,
        lastSummary = lastSummary
    )

    private fun outcome(step: Int, success: Boolean, message: String) = AgentEvent.Outcome(
        stepNo = step,
        success = success,
        message = message,
        observeMs = 100,
        modelMs = 200,
        executeMs = 300
    )

    @Test
    fun modelErrorPointsAtModelReturn() {
        val result = AgentRunResult(false, StopReason.MODEL_ERROR, "模型返回无法解析", 1)
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(
                events = listOf(
                    AgentEvent.Observed(1, "com.tencent.mm", 12, false),
                    AgentEvent.Decision(1, "需要点击微信", "点击微信"),
                    outcome(1, false, "没有找到微信"),
                    AgentEvent.Ended(1, result)
                ),
                result = result
            )
        )
        assertEquals("模型返回", diagnosis.stage)
        assertEquals(1, diagnosis.stepNo)
        assertTrue(diagnosis.detail.contains("最后一个决策"))
    }

    @Test
    fun failedActionPointsAtActionExecution() {
        val result = AgentRunResult(false, StopReason.DEVICE_ERROR, "任务执行中断", 2)
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(
                events = listOf(
                    AgentEvent.Observed(2, "com.tencent.mm", 20, true),
                    AgentEvent.Decision(2, null, "点击搜索"),
                    outcome(2, false, "控件不存在"),
                    AgentEvent.Ended(2, result)
                ),
                result = result
            )
        )
        assertEquals("动作执行", diagnosis.stage)
        assertEquals(2, diagnosis.stepNo)
        assertTrue(diagnosis.detail.contains("最后失败动作：控件不存在"))
    }

    @Test
    fun visionRequiredPointsAtScreenReading() {
        val result = AgentRunResult(false, StopReason.VISION_REQUIRED, "屏幕没有可读文字", 3)
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(
                events = listOf(
                    AgentEvent.Observed(3, "com.example.app", 0, false),
                    AgentEvent.Ended(3, result)
                ),
                result = result
            )
        )
        assertEquals("读屏 / 视觉", diagnosis.stage)
        assertEquals(3, diagnosis.stepNo)
        assertTrue(diagnosis.detail.contains("没有截图"))
    }

    @Test
    fun runningUsesTheLastEventAsTheCurrentStage() {
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(
                events = listOf(
                    AgentEvent.Observed(1, "com.tencent.mm", 8, true),
                    AgentEvent.Decision(1, "打开搜索", "点击搜索")
                ),
                isRunning = true
            )
        )
        assertEquals("模型已返回，等待执行", diagnosis.stage)
        assertEquals(1, diagnosis.stepNo)
        assertEquals("进行中", diagnosis.headline)
    }

    @Test
    fun timelineKeepsOnlyTheNewestSixEvents() {
        val events = (1..7).map { step ->
            outcome(step, false, "第 $step 步失败")
        }
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(events = events, isRunning = true),
            maxTimeline = 6
        )
        assertEquals(6, diagnosis.timeline.size)
        assertEquals(2, diagnosis.timeline.first().stepNo)
        assertEquals(7, diagnosis.timeline.last().stepNo)
        assertTrue(diagnosis.timeline.all { it.failed })
    }

    @Test
    fun clipboardTextCarriesTheStageAndRecentSteps() {
        val result = AgentRunResult(false, StopReason.DEVICE_ERROR, "任务执行中断", 2)
        val state = state(
            events = listOf(
                AgentEvent.Observed(2, "com.tencent.mm", 20, true),
                AgentEvent.Decision(2, null, "点击搜索"),
                outcome(2, false, "控件不存在"),
                AgentEvent.Ended(2, result)
            ),
            result = result
        )
        val text = PhoneRunDiagnostics.formatForClipboard(state)

        assertTrue(text.contains("任务：打开微信"))
        assertTrue(text.contains("定位：动作执行 · 第 2 步"))
        assertTrue(text.contains("控件不存在"))
    }

    @Test
    fun recordTimelineShowsIndependentVerificationAndItsModel() {
        val result = AgentRunResult(true, StopReason.COMPLETED, "已打开目标页面", 2)
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(
                events = listOf(
                    AgentEvent.Observed(2, "com.android.chromium", 20, true),
                    AgentEvent.Verification(
                        stepNo = 2,
                        approved = true,
                        feedback = "当前页面与结果一致",
                        providerName = "Qwen3.8 Flash",
                        modelName = "qwen3.8-flash"
                    ),
                    AgentEvent.Ended(2, result)
                ),
                result = result
            )
        )
        val text = PhoneRunDiagnostics.timelineForRecord(diagnosis)

        assertTrue(text.contains("完成复核：通过"))
        assertTrue(text.contains("Qwen3.8 Flash · qwen3.8-flash"))
        assertTrue(text.contains("当前页面与结果一致"))
    }

    @Test
    fun runningVerificationRejectionUsesContinueStage() {
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(
                events = listOf(
                    AgentEvent.Verification(
                        stepNo = 2,
                        approved = false,
                        feedback = "页面仍是旧状态",
                        providerName = "Qwen3.8 Flash",
                        modelName = "qwen3.8-flash"
                    )
                ),
                isRunning = true
            )
        )
        assertEquals("完成复核未通过，准备继续核对", diagnosis.stage)
    }

    @Test
    fun olderVerificationAttemptsSurviveTheTimelineWindow() {
        val events = listOf(
            AgentEvent.Verification(1, false, "缺少证据", "p", "m"),
            AgentEvent.Verification(2, false, "仍然缺少证据", "p", "m")
        ) + (1..7).map { step ->
            outcome(step, false, "第 $step 步失败")
        }
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(events = events, isRunning = true),
            maxTimeline = 6
        )
        val verificationRows = diagnosis.timeline.filter { it.kind == "完成复核" }
        assertEquals(2, verificationRows.size)
        assertTrue(verificationRows[0].text.contains("缺少证据"))
        assertTrue(verificationRows[1].text.contains("仍然缺少证据"))
    }

    @Test
    fun recordTimelineMarksFailedStepsWithCross() {
        val result = AgentRunResult(false, StopReason.DEVICE_ERROR, "任务执行中断", 2)
        val diagnosis = PhoneRunDiagnostics.summarize(
            state(
                events = listOf(
                    outcome(1, true, "点击成功"),
                    outcome(2, false, "控件不存在"),
                    AgentEvent.Ended(2, result)
                ),
                result = result
            )
        )
        val text = PhoneRunDiagnostics.timelineForRecord(diagnosis)

        assertTrue(text.contains("· 第1步"))
        assertTrue(text.contains("× 第2步"))
        assertTrue(text.contains("控件不存在"))
    }
}
