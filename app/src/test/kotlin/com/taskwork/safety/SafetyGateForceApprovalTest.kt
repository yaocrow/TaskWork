package com.taskwork.safety

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SafetyGateForceApprovalTest {

    private val unknownTarget = RiskAssessment(
        level = RiskLevel.HIGH,
        category = RiskCategory.UNKNOWN_TARGET,
        reason = "坐标点击，目标未经元素校验"
    )

    private val labeledPayment = RiskAssessment(
        level = RiskLevel.HIGH,
        category = RiskCategory.PAYMENT,
        reason = "涉及资金/下单"
    )

    @Test
    fun forceApprovalCallsTheHumanEvenWhenAutomaticModeIsOn() = runBlocking {
        val approvals = AtomicInteger()
        val gate = SafetyGate(
            requireHighRiskApproval = { false },
            approve = { _, _, _, _ ->
                approvals.incrementAndGet()
                ApprovalOutcome.APPROVED
            }
        )

        val decision = gate.check(
            actionLabel = "点击",
            targetLabel = "立即支付",
            assessment = labeledPayment,
            foregroundPackage = "com.example.shop",
            forceApproval = true
        )

        assertTrue(decision is SafetyDecision.Allow)
        assertEquals(1, approvals.get())
    }

    @Test
    fun labeledHighRiskCanRunAutomaticallyWhenUserDisabledApproval() = runBlocking {
        val approvals = AtomicInteger()
        val gate = SafetyGate(
            requireHighRiskApproval = { false },
            approve = { _, _, _, _ ->
                approvals.incrementAndGet()
                ApprovalOutcome.APPROVED
            }
        )

        val decision = gate.check(
            actionLabel = "点击",
            targetLabel = "立即支付",
            assessment = labeledPayment,
            foregroundPackage = "com.example.shop"
        )

        assertTrue(decision is SafetyDecision.Allow)
        assertEquals(0, approvals.get())
    }

    @Test
    fun unknownTargetAlwaysAsksEvenWhenAutomaticModeIsOn() = runBlocking {
        val approvals = AtomicInteger()
        val gate = SafetyGate(
            requireHighRiskApproval = { false },
            approve = { _, _, _, _ ->
                approvals.incrementAndGet()
                ApprovalOutcome.APPROVED
            }
        )

        val decision = gate.check(
            actionLabel = "坐标点击",
            targetLabel = "屏幕坐标 (540, 960)",
            assessment = unknownTarget,
            foregroundPackage = "com.example.news"
        )

        assertTrue(decision is SafetyDecision.Allow)
        assertEquals(1, approvals.get())
    }

    @Test
    fun deniedApprovalNeverRunsTheExternalAction() = runBlocking {
        val gate = SafetyGate(
            requireHighRiskApproval = { true },
            approve = { _, _, _, _ -> ApprovalOutcome.DENIED }
        )

        val decision = gate.check(
            actionLabel = "点击",
            targetLabel = "删除全部记录",
            assessment = labeledPayment,
            foregroundPackage = "com.example.shop",
            forceApproval = true
        )

        assertTrue(decision is SafetyDecision.Deny)
        assertEquals("APPROVAL_DENIED", (decision as SafetyDecision.Deny).errorCode)
    }
}