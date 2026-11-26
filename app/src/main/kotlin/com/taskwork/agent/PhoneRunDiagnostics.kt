package com.taskwork.agent

/** One human-readable row in the recent-run timeline. */
data class PhoneRunTimelineItem(
    val stepNo: Int,
    val kind: String,
    val text: String,
    val failed: Boolean
)

/**
 * A compact diagnosis of the last phone run. It answers one question the old summary could
 * not: did the task stop while reading the screen, while the model was deciding, or while an
 * action was executing?
 */
data class PhoneRunDiagnosis(
    val headline: String,
    val stage: String,
    val stepNo: Int?,
    val detail: String,
    val timeline: List<PhoneRunTimelineItem>
) {
    val location: String
        get() = if (stepNo == null) stage else "$stage · 第 $stepNo 步"
}

object PhoneRunDiagnostics {

    fun summarize(state: AgentRunState, maxTimeline: Int = 6): PhoneRunDiagnosis {
        val events = state.events
        val result = state.result
        val lastEvent = events.lastOrNull()
        val lastObserved = events.filterIsInstance<AgentEvent.Observed>().lastOrNull()
        val lastDecision = events.filterIsInstance<AgentEvent.Decision>().lastOrNull()
        val lastOutcome = events.filterIsInstance<AgentEvent.Outcome>().lastOrNull()
        val lastFailedOutcome = lastOutcome?.takeIf { !it.success }

        // Keep the newest window of execution events, but never drop an older verification
        // verdict: rejected attempts are audit evidence and must survive a long retry loop.
        val retainedIndices = events.indices.toList().takeLast(maxTimeline).toMutableSet()
        events.forEachIndexed { index, event ->
            if (event is AgentEvent.Verification) retainedIndices.add(index)
        }
        val timeline = events.filterIndexed { index, _ -> index in retainedIndices }
            .map(::toTimelineItem)

        if (state.isRunning) {
            val stage = when (lastEvent) {
                is AgentEvent.Observed -> "读屏完成，等待模型"
                is AgentEvent.Decision -> "模型已返回，等待执行"
                is AgentEvent.Outcome -> if (lastEvent.success) {
                    "动作执行成功，等待下一步"
                } else {
                    "动作执行失败，准备重试或刹车"
                }
                is AgentEvent.Checkpoint -> "高风险动作执行前"
                is AgentEvent.AnswerRecorded -> "已记录答案，等待输入"
                is AgentEvent.Verification -> if (lastEvent.approved) {
                    "完成复核已通过，正在收尾"
                } else {
                    "完成复核未通过，准备继续核对"
                }
                is AgentEvent.Ended -> "正在收尾"
                null -> "准备中"
            }
            return PhoneRunDiagnosis(
                headline = "进行中",
                stage = stage,
                stepNo = lastEvent?.stepNo,
                detail = state.progressText,
                timeline = timeline
            )
        }

        if (result == null) {
            return PhoneRunDiagnosis(
                headline = "已结束，但没有结果",
                stage = "执行中断",
                stepNo = lastEvent?.stepNo,
                detail = state.lastSummary ?: "没有留下结束原因",
                timeline = timeline
            )
        }

        val stage: String
        val stepNo: Int?
        when (result.reason) {
            StopReason.COMPLETED -> {
                stage = "完成"
                stepNo = result.steps
            }
            StopReason.NOT_FOUND -> {
                stage = "搜索未找到"
                stepNo = result.steps
            }
            StopReason.MODEL_ERROR -> {
                stage = "模型返回"
                stepNo = lastDecision?.stepNo ?: result.steps
            }
            StopReason.VISION_REQUIRED -> {
                stage = "读屏 / 视觉"
                stepNo = lastObserved?.stepNo ?: result.steps
            }
            StopReason.SECURE_WINDOW -> {
                stage = "读屏 / 截图被系统拒绝"
                stepNo = lastObserved?.stepNo ?: result.steps
            }
            StopReason.DEVICE_ERROR -> {
                stage = if (lastFailedOutcome != null) "动作执行" else "设备连接"
                stepNo = (lastFailedOutcome ?: lastObserved)?.stepNo ?: result.steps
            }
            StopReason.BUDGET -> {
                stage = if (lastFailedOutcome != null) "动作执行 / 连续失败" else "步数预算"
                stepNo = (lastFailedOutcome ?: lastDecision)?.stepNo ?: result.steps
            }
            StopReason.TIMEOUT -> {
                stage = "任务超时"
                stepNo = lastEvent?.stepNo ?: result.steps
            }
            StopReason.NO_PROGRESS -> {
                stage = "页面没有进展"
                stepNo = lastObserved?.stepNo ?: result.steps
            }
            StopReason.NEEDS_USER -> {
                stage = "需要用户登录/授权"
                stepNo = lastObserved?.stepNo ?: result.steps
            }
            StopReason.APPROVAL, StopReason.FORBIDDEN -> {
                stage = "安全拦截"
                stepNo = result.steps
            }
            StopReason.BUSY -> {
                stage = "启动"
                stepNo = result.steps
            }
            StopReason.CANCELLED -> {
                stage = "用户停止"
                stepNo = lastEvent?.stepNo ?: result.steps
            }
        }

        val detail = buildString {
            append(result.message)
            if (result.reason == StopReason.MODEL_ERROR && lastDecision != null) {
                append("；最后一个决策是「${lastDecision.actionLabel}」")
            }
            if (result.reason == StopReason.VISION_REQUIRED && lastObserved != null) {
                append("；该步有 ${lastObserved.elementCount} 个控件，")
                append(if (lastObserved.hasVision) "有截图" else "没有截图")
            }
            if (lastFailedOutcome != null && result.reason != StopReason.MODEL_ERROR) {
                append("；最后失败动作：${lastFailedOutcome.message}")
            }
        }
        val headline = if (result.completed) "完成" else "失败"
        return PhoneRunDiagnosis(
            headline = headline,
            stage = stage,
            stepNo = stepNo,
            detail = detail.ifBlank { state.lastSummary ?: "没有留下细节" },
            timeline = timeline
        )
    }

    /**
     * Plain text suitable for the clipboard or a bug report. It deliberately contains the
     * stage and step, not only the final result, so a failure can be routed without a screenshot.
     */
    fun formatForClipboard(
        state: AgentRunState,
        diagnosis: PhoneRunDiagnosis = summarize(state)
    ): String {
        val status = when {
            state.isRunning -> "进行中"
            state.result?.completed == true -> "完成"
            else -> "失败"
        }
        return buildString {
            appendLine("TaskWork 手机任务诊断")
            appendLine("任务：${state.task}")
            appendLine("Provider：${state.providerName}")
            state.providerModelName.takeIf { it.isNotBlank() }?.let { appendLine("模型：$it") }
            appendLine("状态：$status")
            appendLine("步数：${state.stepCount}")
            appendLine("定位：${diagnosis.location}")
            appendLine("详情：${diagnosis.detail}")
            if (diagnosis.timeline.isNotEmpty()) {
                appendLine("最近步骤：")
                diagnosis.timeline.forEach { item ->
                    appendLine("- 第${item.stepNo}步 ${item.kind}：${item.text}")
                }
            }
        }
    }

    /**
     * Compact newline-separated steps for [TaskRecordEntity.diagnosisSteps]. Failed steps use
     * the "×" prefix so the detail screen can color them without another database column.
     */
    fun timelineForRecord(diagnosis: PhoneRunDiagnosis): String =
        diagnosis.timeline.joinToString("\n") { item ->
            val marker = if (item.failed) "×" else "·"
            "$marker 第${item.stepNo}步 ${item.kind}：${item.text}"
        }

    private fun toTimelineItem(event: AgentEvent): PhoneRunTimelineItem = when (event) {
        is AgentEvent.Observed -> PhoneRunTimelineItem(
            stepNo = event.stepNo,
            kind = "读屏",
            text = buildString {
                append("控件 ${event.elementCount} 个 · ")
                append(if (event.hasVision) "有截图" else "无截图")
                if (event.ocrSummary.isNotEmpty()) append(" · ${event.ocrSummary}")
            },
            failed = false
        )
        is AgentEvent.Decision -> PhoneRunTimelineItem(
            stepNo = event.stepNo,
            kind = "模型返回",
            text = listOfNotNull(event.actionLabel, event.thought?.takeIf { it.isNotBlank() })
                .joinToString(" · "),
            failed = false
        )
        is AgentEvent.Outcome -> PhoneRunTimelineItem(
            stepNo = event.stepNo,
            kind = if (event.success) "动作完成" else "动作失败",
            text = listOfNotNull(event.message, event.timingText.takeIf { it.isNotEmpty() })
                .joinToString(" · "),
            failed = !event.success
        )
        is AgentEvent.Checkpoint -> PhoneRunTimelineItem(
            stepNo = event.stepNo,
            kind = "高风险动作",
            text = event.actionLabel,
            failed = false
        )
        is AgentEvent.AnswerRecorded -> PhoneRunTimelineItem(
            stepNo = event.stepNo,
            kind = "记录答案",
            text = event.entry.question,
            failed = false
        )
        is AgentEvent.Verification -> PhoneRunTimelineItem(
            stepNo = event.stepNo,
            kind = "完成复核",
            text = buildString {
                append(if (event.approved) "通过" else "未通过")
                if (event.modelName.isNotBlank()) {
                    append(" · ${event.providerName} · ${event.modelName}")
                } else if (event.providerName.isNotBlank()) {
                    append(" · ${event.providerName}")
                }
                event.feedback.takeIf { it.isNotBlank() }?.let { append(" · $it") }
            },
            failed = !event.approved
        )
        is AgentEvent.Ended -> PhoneRunTimelineItem(
            stepNo = event.stepNo,
            kind = "结束",
            text = event.result.message,
            failed = !event.result.completed
        )
    }
}
