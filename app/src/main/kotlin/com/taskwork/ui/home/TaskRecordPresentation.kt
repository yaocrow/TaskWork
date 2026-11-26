package com.taskwork.ui.home

import com.taskwork.data.local.entity.TaskRecordEntity

/**
 * Keeps task history formatting out of composables so the home card, detail screen and
 * clipboard all show the same text.
 */
/** Structured view of the persisted completion-verification row. */
data class VerificationEvidence(
    val approved: Boolean,
    val providerName: String,
    val modelName: String,
    val feedback: String,
    val attempts: Int
)

object TaskRecordPresentation {

    /**
     * v0.49.1 wrote the diagnosis as a line in `summary`; v0.49.2 stores it in dedicated
     * columns. Drop every legacy `诊断：` line so the result never repeats it, regardless
     * of whether the line was written before or after the actual result.
     */
    fun resultSummary(record: TaskRecordEntity): String? {
        val lines = record.summary?.lines().orEmpty()
        val resultLines = lines.filterNot { it.trimStart().startsWith("诊断：") }
        return resultLines.joinToString("\n").trim().ifBlank { null }
    }

    fun retryPrompt(record: TaskRecordEntity): String =
        record.taskPrompt?.takeIf { it.isNotBlank() } ?: record.title

    /** Same compact counters the chat shows; null for legacy records without persisted stats. */
    fun stepStatsText(record: TaskRecordEntity): String? {
        if (record.stepTotal <= 0) return null
        return buildString {
            append("共 ").append(record.stepTotal).append(" 步 · 完成 ").append(record.stepDone)
            if (record.stepRetried > 0) append(" · 重试 ").append(record.stepRetried)
            if (record.stepDegraded > 0) append(" · 降级 ").append(record.stepDegraded)
            if (record.stepFailed > 0) append(" · 失败 ").append(record.stepFailed)
        }
    }

    /**
     * Parse the last explicit verification row. The row shape is produced by
     * PhoneRunDiagnostics: `第N步 完成复核：通过/未通过 · Provider · model · feedback`.
     * Legacy COMPLETED records have no such row and must not be presented as verified.
     */
    fun verificationEvidence(record: TaskRecordEntity): VerificationEvidence? {
        val markers = record.diagnosisSteps
            ?.lines()
            ?.map { it.trim() }
            ?.filter { it.contains("完成复核：") }
            .orEmpty()
        val last = markers.lastOrNull() ?: return null
        val payload = last.substringAfter("完成复核：", "").trim()
        if (payload.isBlank()) return null
        val parts = payload.split(" · ")
        val verdict = parts.firstOrNull().orEmpty()
        val approved = when {
            verdict.startsWith("未通过") -> false
            verdict.startsWith("通过") -> true
            else -> return null
        }
        return VerificationEvidence(
            approved = approved,
            providerName = parts.getOrNull(1)?.trim().orEmpty(),
            modelName = parts.getOrNull(2)?.trim().orEmpty(),
            feedback = parts.drop(3).joinToString(" · ").trim(),
            attempts = markers.size
        )
    }

    fun verificationApproved(record: TaskRecordEntity): Boolean =
        verificationEvidence(record)?.approved == true

    /** Model recorded by AgentRunCoordinator before the diagnosis detail. */
    fun executionModel(record: TaskRecordEntity): String? =
        record.diagnosisDetail
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("执行模型：") }
            ?.removePrefix("执行模型：")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    /** True when a screen/vision request was recorded; not used as a completion claim by itself. */
    fun screenshotEvidence(record: TaskRecordEntity): Boolean =
        record.diagnosisSteps
            ?.lineSequence()
            ?.any { line ->
                line.contains("已请求屏幕截图") || line.contains("有截图")
            }
            ?: false

    fun clipboardText(record: TaskRecordEntity): String = buildString {
        appendLine("TaskWork 手机任务诊断")
        appendLine("任务：${record.title}")
        appendLine("状态：${record.status}")
        appendLine("步数：${record.actionCount}")
        stepStatsText(record)?.let { appendLine("步骤统计：$it") }
        record.appPackage?.takeIf { it.isNotBlank() }?.let { appendLine("应用：$it") }
        record.diagnosisLocation?.takeIf { it.isNotBlank() }?.let { appendLine("定位：$it") }
        record.diagnosisDetail?.takeIf { it.isNotBlank() }?.let { appendLine("详情：$it") }
        record.diagnosisSteps?.takeIf { it.isNotBlank() }?.let {
            appendLine("最近步骤：")
            appendLine(it)
        }
        resultSummary(record)?.let { appendLine("结果：$it") }
    }
}
