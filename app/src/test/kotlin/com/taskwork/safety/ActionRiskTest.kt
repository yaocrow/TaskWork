package com.taskwork.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules under test are the contract that stops the agent from spending money, sending messages,
 * deleting data or dialling numbers without a human answering a prompt.
 */
class ActionRiskTest {

    private fun label(text: String) = RiskTarget(text = text)

    // ---- payment --------------------------------------------------------------------------------

    @Test
    fun paymentButtonIsHighRisk() {
        val a = ActionRisk.assessElementAction(label("立即支付"), "com.example.shop")
        assertEquals(RiskLevel.HIGH, a.level)
        assertEquals(RiskCategory.PAYMENT, a.category)
        assertEquals("立即支付", a.matchedKeyword)
    }

    @Test
    fun longestPaymentKeywordWinsSoTheReasonIsPrecise() {
        val a = ActionRisk.assessElementAction(label("确认支付 ¥128.00"), "com.example.shop")
        assertEquals("确认支付", a.matchedKeyword)
    }

    @Test
    fun submitOrderCountsAsPurchaseNotAsPost() {
        val a = ActionRisk.assessElementAction(label("提交订单"), "com.example.shop")
        assertEquals(RiskCategory.PAYMENT, a.category)
        assertEquals(RiskLevel.HIGH, a.level)
    }

    @Test
    fun transferAndTopUpAreHighRisk() {
        assertEquals(RiskCategory.PAYMENT, ActionRisk.assessElementAction(label("转账"), null).category)
        assertEquals(RiskCategory.PAYMENT, ActionRisk.assessElementAction(label("充值"), null).category)
    }

    // ---- sending / deletion / calls ---------------------------------------------------------

    @Test
    fun sendIsHighRisk() {
        val a = ActionRisk.assessElementAction(label("发送"), "com.example.chat")
        assertEquals(RiskLevel.HIGH, a.level)
        assertEquals(RiskCategory.MESSAGING, a.category)
    }

    @Test
    fun longPressOnSendIsCalledOutExplicitly() {
        val a = ActionRisk.assessElementAction(label("发送"), "com.example.chat", isLongPress = true)
        assertTrue(a.reason.contains("长按"))
    }

    @Test
    fun deleteAndLogoutAreHighRisk() {
        assertEquals(RiskCategory.DELETION, ActionRisk.assessElementAction(label("删除"), null).category)
        assertEquals(RiskCategory.DELETION, ActionRisk.assessElementAction(label("退出登录"), null).category)
        assertEquals(RiskLevel.HIGH, ActionRisk.assessElementAction(label("清空聊天记录"), null).level)
    }

    @Test
    fun dialIsHighRisk() {
        val a = ActionRisk.assessElementAction(label("呼叫"), "com.example.dialer")
        assertEquals(RiskCategory.CALL, a.category)
        assertEquals(RiskLevel.HIGH, a.level)
    }

    // ---- forbidden ----------------------------------------------------------------------------

    @Test
    fun credentialFieldIsForbiddenEvenWithApproval() {
        val a = ActionRisk.assessTextInput(RiskTarget(text = "支付密码", editable = true), "123456")
        assertEquals(RiskLevel.FORBIDDEN, a.level)
        assertEquals(RiskCategory.CREDENTIAL, a.category)
    }

    @Test
    fun passwordFlagAloneIsEnoughToForbidInput() {
        val a = ActionRisk.assessTextInput(
            RiskTarget(password = true, editable = true), "secret"
        )
        assertEquals(RiskLevel.FORBIDDEN, a.level)
    }

    @Test
    fun grantingItselfAccessibilityIsForbidden() {
        val a = ActionRisk.assessElementAction(
            label("TaskWork 无障碍服务"), "com.android.settings"
        )
        assertEquals(RiskLevel.FORBIDDEN, a.level)
        assertEquals(RiskCategory.SYSTEM, a.category)
    }

    // ---- low risk stays low (no approval fatigue) --------------------------------------------

    @Test
    fun ordinaryButtonIsLowRisk() {
        val a = ActionRisk.assessElementAction(label("下一步"), "com.example.app")
        assertEquals(RiskLevel.LOW, a.level)
    }

    @Test
    fun cancelIsAlwaysLowRisk() {
        val a = ActionRisk.assessElementAction(label("取消"), "com.example.pay")
        assertEquals(RiskLevel.LOW, a.level)
    }

    @Test
    fun plainTextInputIsLowRisk() {
        val a = ActionRisk.assessTextInput(
            RiskTarget(text = "搜索", editable = true), "咖啡"
        )
        assertEquals(RiskLevel.LOW, a.level)
    }

    // ---- coordinate taps ----------------------------------------------------------------------

    @Test
    fun blindTapInsideAPaymentAppNeedsApproval() {
        val a = ActionRisk.assessCoordinateAction("com.eg.android.AlipayGphone")
        assertEquals(RiskLevel.HIGH, a.level)
    }

    @Test
    fun blindTapElsewhereAlsoNeedsApproval() {
        val a = ActionRisk.assessCoordinateAction("com.example.news")
        assertEquals(RiskLevel.HIGH, a.level)
    }

    @Test
    fun unlabelledElementEvenInAnOrdinaryAppNeedsApproval() {
        val a = ActionRisk.assessElementAction(RiskTarget(), "com.example.news")
        assertEquals(RiskLevel.HIGH, a.level)
        assertEquals(RiskCategory.UNKNOWN_TARGET, a.category)
    }

    @Test
    fun unknownPackageIsNotTreatedAsRisky() {
        assertEquals(false, ActionRisk.isRiskyPackage(null))
        assertEquals(true, ActionRisk.isRiskyPackage("com.android.settings"))
    }

    @Test
    fun selfTestDemoButtonsAreNotMistakenForRisk() {
        // The on-device self test must not stall on an approval prompt.
        assertEquals(
            RiskLevel.LOW,
            ActionRisk.assessElementAction(label("点击按钮（已点击 0 次）"), "com.taskwork.demotarget").level
        )
        assertEquals(
            RiskLevel.LOW,
            ActionRisk.assessElementAction(label("长按区域（已长按 0 次）"), "com.taskwork.demotarget").level
        )
    }
}

class ActionBudgetTest {

    @Test
    fun stepBudgetStopsTheLoop() {
        val budget = ActionBudget(maxSteps = 3)
        assertNull(budget.acquireStep())
        assertNull(budget.acquireStep())
        assertNull(budget.acquireStep())
        assertNotNull(budget.acquireStep())
        assertEquals(3, budget.usedSteps)
    }

    @Test
    fun consecutiveFailuresBreakTheLoop() {
        val budget = ActionBudget(maxSteps = 10, maxConsecutiveFailures = 3)
        assertNull(budget.recordResult(false))
        assertNull(budget.recordResult(false))
        assertNotNull(budget.recordResult(false))
        // The next step is refused outright.
        assertNotNull(budget.acquireStep())
    }

    @Test
    fun aSuccessResetsTheFailureStreak() {
        val budget = ActionBudget(maxSteps = 10, maxConsecutiveFailures = 3)
        assertNull(budget.recordResult(false))
        assertNull(budget.recordResult(false))
        assertNull(budget.recordResult(true))
        assertNull(budget.recordResult(false))
    }

    @Test
    fun resetClearsEverything() {
        val budget = ActionBudget(maxSteps = 1)
        assertNull(budget.acquireStep())
        assertNotNull(budget.acquireStep())
        budget.reset("新任务")
        assertNull(budget.acquireStep())
        assertEquals(1, budget.usedSteps)
    }

    @Test
    fun configureAppliesUserStepCap() {
        val budget = ActionBudget(maxSteps = 50)
        budget.configure(maxSteps = 2, maxApiRequests = 10)
        assertNull(budget.acquireStep())
        assertNull(budget.acquireStep())
        assertNotNull(budget.acquireStep())
    }

    @Test
    fun apiBudgetCountsAndStopsAtCap() {
        val budget = ActionBudget(maxSteps = 50)
        budget.configure(maxSteps = 50, maxApiRequests = 2)
        assertNull(budget.acquireApiRequest())
        assertNull(budget.acquireApiRequest())
        assertNotNull(budget.acquireApiRequest())
        assertEquals(2, budget.usedApiRequests)
    }

    @Test
    fun resetClearsApiCounterButKeepsConfiguredCap() {
        val budget = ActionBudget()
        budget.configure(maxSteps = 10, maxApiRequests = 2)
        assertNull(budget.acquireApiRequest())
        budget.reset("new")
        assertEquals(0, budget.usedApiRequests)
        assertNull(budget.acquireApiRequest())
        assertNull(budget.acquireApiRequest())
        assertNotNull(budget.acquireApiRequest())
    }
}

class SafetyGateTest {

    private fun high() = RiskAssessment(RiskLevel.HIGH, RiskCategory.PAYMENT, "涉及资金")
    private fun low() = RiskAssessment(RiskLevel.LOW, RiskCategory.NONE, "普通")
    private fun forbidden() = RiskAssessment(RiskLevel.FORBIDDEN, RiskCategory.CREDENTIAL, "密码")

    @Test
    fun highRiskNeedsApprovalAndDenialBlocksTheAction() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val gate = SafetyGate(approve = { _, _, _, _ ->
            asked++
            ApprovalOutcome.DENIED
        })
        val decision = gate.check("点击", "立即支付", high(), "com.example.shop")
        assertTrue(decision is SafetyDecision.Deny)
        assertEquals("APPROVAL_DENIED", (decision as SafetyDecision.Deny).errorCode)
        assertEquals(1, asked)
    }

    @Test
    fun approvalLetsExactlyThisActionThrough() = kotlinx.coroutines.runBlocking {
        val gate = SafetyGate(approve = { _, _, _, _ -> ApprovalOutcome.APPROVED })
        assertEquals(SafetyDecision.Allow, gate.check("点击", "立即支付", high(), null))
    }

    @Test
    fun timeoutIsTreatedAsRefusal() = kotlinx.coroutines.runBlocking {
        val gate = SafetyGate(approve = { _, _, _, _ -> ApprovalOutcome.TIMEOUT })
        val decision = gate.check("点击", "立即支付", high(), null)
        assertTrue(decision is SafetyDecision.Deny)
        assertEquals("APPROVAL_TIMEOUT", (decision as SafetyDecision.Deny).errorCode)
    }

    @Test
    fun forbiddenIsNeverPassedToTheApprover() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val gate = SafetyGate(approve = { _, _, _, _ ->
            asked++
            ApprovalOutcome.APPROVED
        })
        val decision = gate.check("输入文本", "支付密码", forbidden(), null)
        assertTrue(decision is SafetyDecision.Deny)
        assertEquals("FORBIDDEN_ACTION", (decision as SafetyDecision.Deny).errorCode)
        assertEquals(0, asked)
    }

    @Test
    fun lowRiskDoesNotBotherTheUser() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val gate = SafetyGate(approve = { _, _, _, _ ->
            asked++
            ApprovalOutcome.APPROVED
        })
        assertEquals(SafetyDecision.Allow, gate.check("点击", "下一步", low(), null))
        assertEquals(0, asked)
    }

    @Test
    fun gateRefusesOnceStepBudgetIsExhausted() = kotlinx.coroutines.runBlocking {
        val budget = ActionBudget(maxSteps = 2)
        val gate = SafetyGate(budget, approve = { _, _, _, _ -> ApprovalOutcome.APPROVED })
        assertEquals(SafetyDecision.Allow, gate.check("点击", "下一步", low(), null))
        assertEquals(SafetyDecision.Allow, gate.check("点击", "下一步", low(), null))
        val third = gate.check("点击", "下一步", low(), null)
        assertTrue(third is SafetyDecision.Deny)
        assertEquals("STEP_BUDGET_EXCEEDED", (third as SafetyDecision.Deny).errorCode)
    }

    @Test
    fun autoModeAllowsHighRiskWithoutAskingTheUser() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val gate = SafetyGate(
            requireHighRiskApproval = { false },
            approve = { _, _, _, _ ->
                asked++
                ApprovalOutcome.DENIED
            }
        )
        assertEquals(SafetyDecision.Allow, gate.check("点击", "立即支付", high(), "com.example.shop"))
        assertEquals(0, asked)
    }

    @Test
    fun forbiddenActionStaysBlockedInAutoMode() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val gate = SafetyGate(
            requireHighRiskApproval = { false },
            approve = { _, _, _, _ ->
                asked++
                ApprovalOutcome.APPROVED
            }
        )
        val decision = gate.check("输入文本", "支付密码", forbidden(), null)
        assertTrue(decision is SafetyDecision.Deny)
        assertEquals("FORBIDDEN_ACTION", (decision as SafetyDecision.Deny).errorCode)
        assertEquals(0, asked)
    }
}
