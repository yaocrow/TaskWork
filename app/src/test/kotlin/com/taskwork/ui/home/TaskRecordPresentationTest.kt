package com.taskwork.ui.home

import com.taskwork.data.local.entity.TaskRecordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRecordPresentationTest {

    @Test
    fun legacyDiagnosisLineIsNotRepeatedInTheResult() {
        val record = record(
            summary = "诊断：动作执行 · 第 2 步\n点击失败\n可回退点：第 1 步「打开微信」"
        )
        assertEquals("点击失败\n可回退点：第 1 步「打开微信」", TaskRecordPresentation.resultSummary(record))
    }

    @Test
    fun legacyDiagnosisAfterResultIsAlsoRemoved() {
        val record = record(
            summary = "结果：停在桌面\n诊断：动作执行 · 第 3 步"
        )
        assertEquals("结果：停在桌面", TaskRecordPresentation.resultSummary(record))
    }

    @Test
    fun resultStaysNullWhenOnlyDiagnosisWasSaved() {
        assertNull(TaskRecordPresentation.resultSummary(record(summary = "诊断：启动 · 第 1 步")))
    }

    @Test
    fun clipboardTextContainsStageStepsAndResult() {
        val text = TaskRecordPresentation.clipboardText(
            record(
                summary = "点击失败",
                diagnosisLocation = "动作执行 · 第 2 步",
                diagnosisDetail = "控件不存在",
                diagnosisSteps = "· 第2步 动作：点击搜索\n× 第2步 动作：控件不存在"
            )
        )
        assertTrue(text.contains("定位：动作执行 · 第 2 步"))
        assertTrue(text.contains("控件不存在"))
        assertTrue(text.contains("最近步骤："))
        assertTrue(text.contains("× 第2步 动作：控件不存在"))
        assertTrue(text.contains("结果：点击失败"))
    }

    @Test
    fun retryPromptPrefersTheFullTaskOverTheTruncatedTitle() {
        val record = TaskRecordEntity(
            id = 2L,
            title = "打开微信找到张三并发送一条很长的",
            taskPrompt = "打开微信找到张三并发送一条很长的测试消息，最后确认发送成功",
            status = "COMPLETED"
        )
        assertEquals(
            "打开微信找到张三并发送一条很长的测试消息，最后确认发送成功",
            TaskRecordPresentation.retryPrompt(record)
        )
        assertEquals(record.title, TaskRecordPresentation.retryPrompt(record.copy(taskPrompt = null)))
    }

    @Test
    fun explicitApprovedVerificationIsDetected() {
        val record = record(
            summary = "完成",
            diagnosisSteps = "· 第2步 完成复核：通过 · Qwen3.8 Flash · qwen3.8-flash · 页面一致"
        )
        assertTrue(TaskRecordPresentation.verificationApproved(record))
        val evidence = TaskRecordPresentation.verificationEvidence(record)
        assertEquals(true, evidence?.approved)
        assertEquals("Qwen3.8 Flash", evidence?.providerName)
        assertEquals("qwen3.8-flash", evidence?.modelName)
        assertEquals("页面一致", evidence?.feedback)
        assertEquals(1, evidence?.attempts)
    }

    @Test
    fun lastVerificationAttemptWinsAndAttemptsAreCounted() {
        val record = record(
            summary = "完成",
            diagnosisSteps = listOf(
                "× 第2步 完成复核：未通过 · 缺少页面证据",
                "· 第2步 完成复核：通过 · Qwen3.8 Flash · qwen3.8-flash · 已核对"
            ).joinToString("\n")
        )
        val evidence = TaskRecordPresentation.verificationEvidence(record)
        assertEquals(true, evidence?.approved)
        assertEquals(2, evidence?.attempts)
        assertEquals("已核对", evidence?.feedback)
    }

    @Test
    fun executionModelIsReadFromTheDiagnosisDetail() {
        val record = record(
            summary = "完成",
            diagnosisDetail = "执行模型：Qwen3.8 Flash · qwen3.8-flash\n页面与结果一致"
        )
        assertEquals("Qwen3.8 Flash · qwen3.8-flash", TaskRecordPresentation.executionModel(record))
        assertNull(TaskRecordPresentation.executionModel(record.copy(diagnosisDetail = null)))
    }

    @Test
    fun rejectedVerificationIsNotMistakenForApproval() {
        val record = record(
            summary = "继续核对",
            diagnosisSteps = "· 第2步 完成复核：未通过 · 页面仍是旧状态"
        )
        assertEquals(false, TaskRecordPresentation.verificationApproved(record))
    }

    @Test
    fun legacyCompletedRecordWithoutVerificationRowIsNotClaimedAsVerified() {
        val record = record(
            summary = "完成",
            diagnosisSteps = "· 第2步 结束：已完成"
        )
        assertEquals(false, TaskRecordPresentation.verificationApproved(record))
    }

    @Test
    fun screenshotEvidenceRequiresAnActualScreenshotRow() {
        val record = record(
            summary = "完成",
            diagnosisSteps = "· 第1步 读屏：控件 20 个 · 无截图\n· 第1步 动作完成：已请求屏幕截图"
        )
        assertTrue(TaskRecordPresentation.screenshotEvidence(record))
        assertEquals(
            false,
            TaskRecordPresentation.screenshotEvidence(record.copy(diagnosisSteps = "· 第1步 读屏：控件 20 个 · 无截图"))
        )
    }

    private fun record(
        summary: String?,
        diagnosisLocation: String? = null,
        diagnosisDetail: String? = null,
        diagnosisSteps: String? = null
    ) = TaskRecordEntity(
        id = 1L,
        title = "打开微信",
        status = "DEVICE_ERROR",
        summary = summary,
        diagnosisLocation = diagnosisLocation,
        diagnosisDetail = diagnosisDetail,
        diagnosisSteps = diagnosisSteps
    )
}
