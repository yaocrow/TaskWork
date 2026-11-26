package com.taskwork.safety

import java.lang.System

/**
 * One decision about one action. Denials carry a machine-readable code so the caller (and later
 * the agent loop) can distinguish "user said no" from "policy forbids this outright".
 */
sealed interface SafetyDecision {
    data object Allow : SafetyDecision
    data class Deny(
        val errorCode: String,
        val message: String,
        val level: RiskLevel,
        val category: RiskCategory
    ) : SafetyDecision
}

/** Bounded in-memory audit trail. Never stores entered text, only labels and verdicts. */
object ActionAudit {
    data class Entry(
        val atMillis: Long,
        val action: String,
        val target: String,
        val level: RiskLevel,
        val category: RiskCategory,
        val verdict: String
    )

    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun record(action: String, target: String, assessment: RiskAssessment, verdict: String) {
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(
            Entry(
                // Plain wall-clock time keeps this object free of platform dependencies, so the
                // rules and the gate stay runnable in JVM unit tests.
                atMillis = System.currentTimeMillis(),
                action = action,
                target = target.take(MAX_TARGET_CHARS),
                level = assessment.level,
                category = assessment.category,
                verdict = verdict
            )
        )
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()

    private const val MAX_ENTRIES = 100
    private const val MAX_TARGET_CHARS = 60
}

/**
 * The gate every action must pass before the actuator is allowed to touch the screen.
 *
 * It is deliberately synchronous in its rules and suspending only where a human must answer,
 * so a model-driven loop cannot bypass it by "not awaiting".
 */
class SafetyGate(
    val budget: ActionBudget = ActionBudget(),
    /**
     * Whether labeled high-risk actions need a human tap. New installs default to `true`;
     * an explicit saved `false` is honored. A coordinate tap or an unlabeled target is
     * always approved by a human regardless of this setting, because there is no local
     * label to verify what sits under the point.
     */
    private val requireHighRiskApproval: suspend () -> Boolean = { true },
    private val approve: suspend (
        actionLabel: String,
        targetLabel: String,
        assessment: RiskAssessment,
        foregroundPackage: String?
    ) -> ApprovalOutcome = { action, target, assessment, pkg ->
        ApprovalCenter.request(
            actionLabel = action,
            targetLabel = target,
            reason = assessment.reason,
            category = assessment.category,
            foregroundPackage = pkg
        )
    }
) {

    /**
     * @param actionLabel human wording, e.g. "点击" / "输入文本"
     * @param targetLabel what it points at, e.g. "立即支付"
     */
    suspend fun check(
        actionLabel: String,
        targetLabel: String,
        assessment: RiskAssessment,
        foregroundPackage: String?,
        /** MCP writes force a one-shot human check even when automatic mode is on. */
        forceApproval: Boolean = false
    ): SafetyDecision {
        budget.acquireStep()?.let { stopReason ->
            ActionAudit.record(actionLabel, targetLabel, assessment, "拒绝:预算")
            return SafetyDecision.Deny(
                errorCode = "STEP_BUDGET_EXCEEDED",
                message = stopReason,
                level = assessment.level,
                category = assessment.category
            )
        }

        return when (assessment.level) {
            RiskLevel.FORBIDDEN -> {
                ActionAudit.record(actionLabel, targetLabel, assessment, "拒绝:禁止")
                SafetyDecision.Deny(
                    errorCode = "FORBIDDEN_ACTION",
                    message = "${assessment.reason}。该动作 AI 永久无权执行。",
                    level = assessment.level,
                    category = assessment.category
                )
            }

            RiskLevel.HIGH -> {
                // A coordinate tap or an unlabeled control has no local label to verify.
                // Even in automatic mode, a human must see and approve it.
                val unverifiableTarget = assessment.category == RiskCategory.UNKNOWN_TARGET
                if (!forceApproval && !unverifiableTarget && !requireHighRiskApproval()) {
                    // Automatic mode: the local checks above already passed, so the step runs
                    // without a notification round trip. It is still recorded for audit.
                    ActionAudit.record(
                        actionLabel, targetLabel, assessment,
                        "自动放行:${assessment.category}"
                    )
                    return SafetyDecision.Allow
                }
                when (
                    approve(actionLabel, targetLabel, assessment, foregroundPackage)
                ) {
                    ApprovalOutcome.APPROVED -> {
                        ActionAudit.record(actionLabel, targetLabel, assessment, "批准")
                        SafetyDecision.Allow
                    }

                    ApprovalOutcome.DENIED -> deny(
                        actionLabel, targetLabel, assessment, "APPROVAL_DENIED",
                        "你拒绝了该操作（${assessment.reason}），未执行。"
                    )

                    ApprovalOutcome.TIMEOUT -> deny(
                        actionLabel, targetLabel, assessment, "APPROVAL_TIMEOUT",
                        "等待审批超时（60 秒无响应），按拒绝处理，未执行。"
                    )

                    ApprovalOutcome.BUSY -> deny(
                        actionLabel, targetLabel, assessment, "APPROVAL_BUSY",
                        "已有审批正在等待，本次操作未执行。"
                    )
                }
            }

            RiskLevel.MEDIUM -> {
                ActionAudit.record(actionLabel, targetLabel, assessment, "放行:记录")
                SafetyDecision.Allow
            }

            RiskLevel.LOW -> {
                ActionAudit.record(actionLabel, targetLabel, assessment, "放行")
                SafetyDecision.Allow
            }
        }
    }

    /** Feeds the outcome back so the failure-streak brake can work. */
    fun recordResult(success: Boolean): String? = budget.recordResult(success)

    private fun deny(
        actionLabel: String,
        targetLabel: String,
        assessment: RiskAssessment,
        code: String,
        message: String
    ): SafetyDecision {
        ActionAudit.record(actionLabel, targetLabel, assessment, "拒绝:$code")
        return SafetyDecision.Deny(code, message, assessment.level, assessment.category)
    }
}

