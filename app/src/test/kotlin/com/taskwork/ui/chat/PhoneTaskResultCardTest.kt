package com.taskwork.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTaskResultCardTest {

    @Test
    fun completedSettingsTaskKeepsConclusionAndStepCount() {
        val result = parsePhoneTaskResult(
            """
            【手机任务】已完成（COMPLETED）
            已成功打开设置并进入 Wi-Fi 页面。当前已连接的无线网络名称为：**TP-Link_6de0f06d8198**（状态：已连接）。
            共执行 5 步。
            """.trimIndent()
        )

        requireNotNull(result)
        assertEquals("已完成", result.statusLabel)
        assertEquals("COMPLETED", result.reason)
        assertEquals(5, result.steps)
        assertEquals(PhoneTaskResultTone.SUCCESS, result.tone)
        assertEquals(PhoneTaskVerification.NOT_RECORDED, result.verification)
        assertNull(result.verificationDetail)
        assertTrue(result.conclusion.contains("TP-Link_6de0f06d8198"))
        assertFalse(result.conclusion.contains("**"))
        assertFalse(result.conclusion.contains("共执行"))
    }

    @Test
    fun cancelledTaskUsesWarningToneWithoutInventingSuccess() {
        val result = parsePhoneTaskResult(
            """
            【手机任务】已停止（CANCELLED）
            用户中途停止了任务。
            共执行 3 步。
            任务记录已保存。
            """.trimIndent()
        )

        requireNotNull(result)
        assertEquals("已停止", result.statusLabel)
        assertEquals(PhoneTaskResultTone.WARNING, result.tone)
        assertEquals(3, result.steps)
        assertEquals("用户中途停止了任务。", result.conclusion)
    }

    @Test
    fun completedTaskReadsExplicitVerificationEvidence() {
        val result = parsePhoneTaskResult(
            """
            【手机任务】已完成（COMPLETED）
            已找到路线并停留在方案页。
            共执行 8 步。
            完成复核：通过 · Qwen · qwen3.8-flash · 页面证据与目标一致
            """.trimIndent()
        )

        requireNotNull(result)
        assertEquals(PhoneTaskVerification.APPROVED, result.verification)
        assertEquals("Qwen · qwen3.8-flash · 页面证据与目标一致", result.verificationDetail)
        assertFalse(result.conclusion.contains("完成复核"))
    }

    @Test
    fun rejectedVerificationIsNotPresentedAsSuccess() {
        val result = parsePhoneTaskResult(
            """
            【手机任务】已停止（MODEL_ERROR）
            完成结果连续两次未通过独立复核。
            共执行 7 步。
            完成复核：未通过 · Qwen · qwen3.8-flash · 缺少最终页面证据
            """.trimIndent()
        )

        requireNotNull(result)
        assertEquals(PhoneTaskVerification.REJECTED, result.verification)
        assertEquals(PhoneTaskResultTone.DANGER, result.tone)
        assertTrue(result.verificationDetail.orEmpty().contains("缺少最终页面证据"))
    }

    @Test
    fun ordinaryAssistantMessageIsNotACard() {
        assertNull(parsePhoneTaskResult("今天天气不错。"))
    }
}
