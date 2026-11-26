package com.taskwork.agent

import com.taskwork.phone.actuator.ActionResult

/** Why a run stopped. */
enum class StopReason {
    /** Model emitted finish. */
    COMPLETED,

    /** A search was submitted and the app explicitly reported an empty result. */
    NOT_FOUND,

    /** Step budget or consecutive-failure brake tripped. */
    BUDGET,

    /** A high-risk action was denied/timed out, or a forbidden action was blocked. */
    APPROVAL,

    /** Forbidden action the model can never perform. */
    FORBIDDEN,

    /** The user cancelled the run. */
    CANCELLED,

    /** The current foreground window is a secure (FLAG_SECURE) window; automation paused. */
    SECURE_WINDOW,

    /** Whole-run wall-clock timeout. */
    TIMEOUT,

    /** The run kept returning to the same few screens without recording any progress. */
    NO_PROGRESS,

    /** The current page needs the user (login, registration, authorization) before it can continue. */
    NEEDS_USER,

    /** Provider/network error or repeated unparseable actions. */
    MODEL_ERROR,

    /** The device became unavailable mid-run: accessibility service died, screen turned off, etc. */
    DEVICE_ERROR,

    /** Another device session (task or self-test) is already running. */
    BUSY,

    /** The screen has no readable text and no screenshot, so the model is blind. */
    VISION_REQUIRED
}

/** Terminal summary of one run. */
data class AgentRunResult(
    val completed: Boolean,
    val reason: StopReason,
    val message: String,
    val steps: Int
)

/** Step-level events emitted as the loop progresses, for live UI display. */
sealed interface AgentEvent {
    val stepNo: Int

    /** A fresh observation was taken. */
    data class Observed(
        override val stepNo: Int,
        val foregroundPackage: String?,
        val elementCount: Int,
        val hasVision: Boolean,
        /** Time spent in the on-device OCR pass; 0 when it was skipped. */
        val ocrMs: Long = 0,
        val ocrLines: Int = 0,
        val ocrChars: Int = 0,
        /** Rain Classroom page label when this screen was recognised; null otherwise. */
        val rainClassroomPage: String? = null,
        /** Local completion hint such as "已填/已选 7/10 题"; null when not a worksheet. */
        val homeworkAudit: String? = null,
        /** Cross-screen progress such as "已见 18 题 · 完成 12 · 待补 第3、7题". */
        val homeworkProgress: String? = null
    ) : AgentEvent {
        val ocrSummary: String
            get() = if (ocrLines <= 0) "" else "本地 OCR ${ocrLines} 行/${ocrChars} 字 ${formatMs(ocrMs)}"
    }

    /** The model returned a decision. */
    data class Decision(
        override val stepNo: Int,
        val thought: String?,
        val actionLabel: String,
        /** Model request time for this decision; 0 when a caller did not measure it. */
        val modelMs: Long = 0
    ) : AgentEvent

    /**
     * An action finished executing.
     *
     * The three timings are measured by the loop (0 when a caller did not provide them) and
     * exist so the UI can show where a step actually spent its time: slow screen reading,
     * slow model, or slow actuation.
     */
    data class Outcome(
        override val stepNo: Int,
        val success: Boolean,
        val message: String,
        val observeMs: Long = 0,
        val modelMs: Long = 0,
        val executeMs: Long = 0,
        /** Bytes of the screenshot attached to this step; 0 when the step was text-only. */
        val visionBytes: Int = 0
    ) : AgentEvent {
        /** e.g. "读屏 90ms · 模型 2.1s · 执行 260ms · 图片 96KB". */
        val timingText: String
            get() {
                if (observeMs <= 0 && modelMs <= 0 && executeMs <= 0) return ""
                val base = "读屏 ${formatMs(observeMs)} · 模型 ${formatMs(modelMs)} · 执行 ${formatMs(executeMs)}"
                return if (visionBytes > 0) "$base · 图片 ${formatBytes(visionBytes)}" else base
            }
    }

    /**
     * A marker recorded immediately before an irreversible action (submit/send/pay/delete).
     * The user can use it to undo or navigate back if the outcome is wrong.
     */
    data class Checkpoint(
        override val stepNo: Int,
        val actionLabel: String,
        val packageName: String?
    ) : AgentEvent

    /**
     * The model recorded one answer in the local ledger. Emitted immediately, before the
     * device action that types it, so the panel shows the intended answer even if typing fails.
     */
    data class AnswerRecorded(
        override val stepNo: Int,
        val entry: AnswerEntry
    ) : AgentEvent

    /**
     * The independent completion check returned a verdict. Emitted before [Ended] so the task
     * detail can show who approved the finish and which model produced it instead of inferring
     * verification from a COMPLETED status.
     */
    data class Verification(
        override val stepNo: Int,
        val approved: Boolean,
        val feedback: String,
        val providerName: String,
        val modelName: String,
        /** Wall time spent in the fresh observe + independent completion check. */
        val elapsedMs: Long = 0
    ) : AgentEvent

    /** The run ended. Always the last event of a successful collection. */
    data class Ended(
        override val stepNo: Int,
        val result: AgentRunResult
    ) : AgentEvent
}

private fun formatBytes(bytes: Int): String =
    if (bytes < 1_024) "${bytes}B" else "${bytes / 1_024}KB"

private fun formatMs(ms: Long): String =
    if (ms < 1_000L) "${ms}ms"
    else String.format(java.util.Locale.ROOT, "%.1fs", ms / 1000.0)

/** Error codes that must terminate the loop rather than being fed back for another try. */
internal val TERMINAL_ERROR_CODES = setOf(
    "STEP_BUDGET_EXCEEDED",
    "FORBIDDEN_ACTION",
    "APPROVAL_DENIED",
    "APPROVAL_TIMEOUT",
    "APPROVAL_BUSY",
    "ABORTED",
    "SECRET_INPUT_REFUSED"
)

internal fun stopReasonForCode(code: String?): StopReason = when (code) {
    "STEP_BUDGET_EXCEEDED" -> StopReason.BUDGET
    "FORBIDDEN_ACTION" -> StopReason.FORBIDDEN
    "ABORTED" -> StopReason.DEVICE_ERROR
    "SECRET_INPUT_REFUSED" -> StopReason.FORBIDDEN
    else -> StopReason.APPROVAL
}

fun ActionResult.terminalReason(): StopReason? =
    if (errorCode != null && TERMINAL_ERROR_CODES.contains(errorCode))
        stopReasonForCode(errorCode)
    else null

