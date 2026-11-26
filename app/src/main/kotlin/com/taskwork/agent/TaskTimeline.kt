package com.taskwork.agent

/** What a single row in the task plan panel is doing right now. */
enum class TaskStepStatus { OBSERVING, RUNNING, DONE, FAILED, REPLANNED, DEGRADED }

/** One step of the agent loop, merged from its Observed/Decision/Checkpoint/Outcome events. */
data class TaskStepView(
    val stepNo: Int,
    val actionLabel: String = "读取屏幕",
    val thought: String? = null,
    val status: TaskStepStatus = TaskStepStatus.OBSERVING,
    val message: String? = null,
    val observeMs: Long = 0,
    val modelMs: Long = 0,
    val executeMs: Long = 0,
    val visionBytes: Int = 0,
    val ocrLines: Int = 0,
    val ocrChars: Int = 0,
    val ocrMs: Long = 0,
    val checkpoint: Boolean = false
) {
    val timingText: String
        get() {
            if (observeMs <= 0 && modelMs <= 0 && executeMs <= 0) return ""
            return "读屏 ${formatDuration(observeMs)} · 模型 ${formatDuration(modelMs)} · 执行 ${formatDuration(executeMs)}"
        }

    val ocrText: String
        get() = if (ocrLines <= 0) "" else "本地 OCR $ocrLines 行 / $ocrChars 字（${formatDuration(ocrMs)}）"
}

/** Aggregated view used by the chat panel so the UI never walks raw events itself. */
data class TaskPlanSummary(
    val steps: List<TaskStepView> = emptyList(),
    /**
     * Total number of steps. When [steps] is available this equals [steps].size. A
     * persisted summary has no event rows, so it carries the count explicitly.
     */
    val stepCount: Int = steps.size,
    val observeMs: Long = 0,
    val modelMs: Long = 0,
    val executeMs: Long = 0,
    val doneCount: Int = 0,
    val failedCount: Int = 0,
    /** A batch target disappeared because the screen changed; no action was dispatched. */
    val replannedCount: Int = 0,
    /** A non-critical capability fell back successfully, e.g. screenshot -> OCR text. */
    val degradedCount: Int = 0,
    /** True only when the run ended with an accepted COMPLETED result. */
    val completed: Boolean = false,
    /**
     * True when the run ended without a completed result — a brake (budget, no progress,
     * device error) or an explicit failure. Used to keep the mascot from sounding cheerful
     * after a run that did not actually finish.
     */
    val stopped: Boolean = false
) {
    val lastStepNo: Int get() = steps.lastOrNull()?.stepNo ?: stepCount
}

/**
 * Rebuilds the compact statistics card from task-record counters. The per-step event
 * rows are intentionally not persisted, so [TaskPlanSummary.steps] stays empty; the
 * summary line and mascot still need the totals.
 */
fun persistedTaskSummary(
    stepTotal: Int,
    stepDone: Int,
    stepRetried: Int,
    stepDegraded: Int,
    stepFailed: Int,
    completed: Boolean
): TaskPlanSummary? {
    if (stepTotal <= 0) return null
    return TaskPlanSummary(
        steps = emptyList(),
        stepCount = stepTotal,
        doneCount = stepDone.coerceAtLeast(0),
        failedCount = stepFailed.coerceAtLeast(0),
        replannedCount = stepRetried.coerceAtLeast(0),
        degradedCount = stepDegraded.coerceAtLeast(0),
        completed = completed,
        stopped = !completed
    )
}

object TaskTimeline {

    fun build(events: List<AgentEvent>): TaskPlanSummary {
        val byStep = LinkedHashMap<Int, TaskStepView>()
        var completed = false
        var stopped = false
        for (event in events) {
            when (event) {
                is AgentEvent.Observed -> {
                    val current = byStep[event.stepNo]
                    byStep[event.stepNo] = (current ?: TaskStepView(event.stepNo)).copy(
                        // The observation itself has finished by the time this event is emitted.
                        // The model is now deciding the next action; showing "读取屏幕" for the
                        // whole inference window made the UI claim screen reading was slow.
                        actionLabel = "分析屏幕",
                        ocrLines = event.ocrLines,
                        ocrChars = event.ocrChars,
                        ocrMs = event.ocrMs
                    )
                }
                is AgentEvent.Decision -> {
                    val current = byStep[event.stepNo]
                    byStep[event.stepNo] = (current ?: TaskStepView(event.stepNo)).copy(
                        actionLabel = event.actionLabel,
                        thought = event.thought,
                        status = TaskStepStatus.RUNNING
                    )
                }
                is AgentEvent.Checkpoint -> {
                    val current = byStep[event.stepNo]
                    byStep[event.stepNo] = (current ?: TaskStepView(event.stepNo)).copy(
                        checkpoint = true
                    )
                }
                is AgentEvent.Outcome -> {
                    val current = byStep[event.stepNo]
                    byStep[event.stepNo] = (current ?: TaskStepView(event.stepNo)).copy(
                        status = if (event.success) TaskStepStatus.DONE else classifyFailure(event.message),
                        message = event.message,
                        observeMs = event.observeMs,
                        modelMs = event.modelMs,
                        executeMs = event.executeMs,
                        visionBytes = event.visionBytes
                    )
                }
                // Answers are rendered by the dedicated answer section, not as a step row.
                is AgentEvent.AnswerRecorded -> Unit
                // Verification is task-level evidence, rendered in the task record detail.
                // An approved verdict also closes the final step: a locally completed task
                // emits no synthetic Outcome, so without this the compact record would say
                // "共 3 步 · 完成 2" beside a COMPLETED result.
                is AgentEvent.Verification -> {
                    if (event.approved) {
                        val current = byStep[event.stepNo]
                        if (current != null && current.status != TaskStepStatus.DONE) {
                            byStep[event.stepNo] = current.copy(status = TaskStepStatus.DONE)
                        }
                    }
                }
                is AgentEvent.Ended -> {
                    completed = event.result.completed
                    stopped = !event.result.completed
                    // A finish-only step has a Decision but no Outcome: the action is not
                    // executed on screen. Once the run completes, that last row must not keep
                    // rendering as RUNNING — otherwise the compact chat record says 执行中 beside
                    // a task that is already COMPLETED.
                    if (event.result.completed) {
                        byStep.entries.maxByOrNull { it.key }?.let { (stepNo, current) ->
                            if (current.status == TaskStepStatus.RUNNING) {
                                byStep[stepNo] = current.copy(status = TaskStepStatus.DONE)
                            }
                        }
                    }
                }
            }
        }
        val steps = byStep.values.sortedBy { it.stepNo }
        return TaskPlanSummary(
            steps = steps,
            stepCount = steps.size,
            observeMs = steps.sumOf { it.observeMs },
            modelMs = steps.sumOf { it.modelMs },
            executeMs = steps.sumOf { it.executeMs },
            doneCount = steps.count { it.status == TaskStepStatus.DONE },
            failedCount = steps.count { it.status == TaskStepStatus.FAILED },
            replannedCount = steps.count { it.status == TaskStepStatus.REPLANNED },
            degradedCount = steps.count { it.status == TaskStepStatus.DEGRADED },
            completed = completed,
            stopped = stopped
        )
    }

    private fun classifyFailure(message: String?): TaskStepStatus {
        val text = message.orEmpty()
        return when {
            // The navigation screen forbids screenshots; the run continues from OCR text.
            // `lookOnly` uses the wording "截图未取得", while the batch path uses
            // "截图未获取" or "截图失败"; all are a successful OCR fallback, not a hard failure.
            text.contains("截图未获取") ||
                text.contains("截图未取得") ||
                text.contains("截图失败") ||
                text.contains("截图不可用") -> TaskStepStatus.DEGRADED
            // A batched target vanished after the screen changed. No action was dispatched,
            // so the model re-observes and replans instead of treating this as a hard failure.
            text.contains("找不到批量动作的目标元素") || text.contains("界面已变化") ->
                TaskStepStatus.REPLANNED
            else -> TaskStepStatus.FAILED
        }
    }
}

fun formatDuration(ms: Long): String =
    if (ms < 1_000L) "${ms}ms"
    else String.format(java.util.Locale.ROOT, "%.1fs", ms / 1000.0)
