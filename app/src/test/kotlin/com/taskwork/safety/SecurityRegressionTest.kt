package com.taskwork.safety

import com.taskwork.agent.StopReason
import com.taskwork.agent.terminalReason
import com.taskwork.phone.actuator.ActionMethod
import com.taskwork.phone.actuator.ActionResult
import com.taskwork.phone.actuator.SecretInputGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for safety shortcuts that must not be bypassed by ambiguous labels. */
class SecurityRegressionTest {

    private fun label(text: String) = RiskTarget(text = text)

    @Test
    fun exactDismissLabelRemainsLowRisk() {
        val a = ActionRisk.assessElementAction(label("关闭"), "com.example.app")
        assertEquals(RiskLevel.LOW, a.level)
    }

    @Test
    fun compoundDismissLabelDoesNotBypassDeletionApproval() {
        val a = ActionRisk.assessElementAction(label("关闭并删除"), "com.example.app")
        assertEquals(RiskLevel.HIGH, a.level)
        assertEquals(RiskCategory.DELETION, a.category)
    }

    @Test
    fun paymentPasswordIsForbiddenRatherThanMerelyApproved() {
        val a = ActionRisk.assessElementAction(
            RiskTarget(text = "支付密码", editable = true),
            "com.example.shop"
        )
        assertEquals(RiskLevel.FORBIDDEN, a.level)
        assertEquals(RiskCategory.CREDENTIAL, a.category)
    }

    @Test
    fun resourceIdCanIdentifyAPaymentButtonWithoutText() {
        val a = ActionRisk.assessElementAction(
            RiskTarget(viewId = "com.example:id/btn_pay"),
            "com.example.shop"
        )
        assertEquals(RiskLevel.HIGH, a.level)
        assertEquals(RiskCategory.PAYMENT, a.category)
    }

    @Test
    fun cardNumberFieldIsForbiddenForTextInput() {
        val a = ActionRisk.assessTextInput(
            RiskTarget(text = "Card number", viewId = "et_card_number", editable = true),
            "4242 4242 4242 4242"
        )
        assertEquals(RiskLevel.FORBIDDEN, a.level)
        assertEquals(RiskCategory.CREDENTIAL, a.category)
    }

    @Test
    fun ordinarySpinnerIsNotConfusedWithPin() {
        assertFalse(
            SecretInputGuard.isSecret(
                isPassword = false,
                viewId = "com.example:id/spinner",
                hintText = "Choose an item",
                text = null,
                description = null
            )
        )
    }

    @Test
    fun cardNumberAndCamelCaseOtpIdsAreSecret() {
        assertTrue(
            SecretInputGuard.isSecret(
                isPassword = false,
                viewId = "et_card_number",
                hintText = null,
                text = null,
                description = null
            )
        )
        assertTrue(
            SecretInputGuard.isSecret(
                isPassword = false,
                viewId = "otpInput",
                hintText = null,
                text = null,
                description = null
            )
        )
    }

    @Test
    fun systemUiAndPermissionDialogsAreNeverOperated() {
        assertEquals(
            RiskLevel.FORBIDDEN,
            ActionRisk.assessElementAction(label("允许"), "com.android.permissioncontroller").level
        )
        assertEquals(
            RiskLevel.FORBIDDEN,
            ActionRisk.assessElementAction(label("飞行模式"), "com.android.systemui").level
        )
        assertEquals(
            RiskLevel.FORBIDDEN,
            ActionRisk.assessCoordinateAction("com.android.packageinstaller").level
        )
    }

    @Test
    fun factoryResetIsForbiddenEvenInsideSettings() {
        val a = ActionRisk.assessElementAction(
            label("恢复出厂设置"),
            "com.android.settings"
        )
        assertEquals(RiskLevel.FORBIDDEN, a.level)
        assertEquals(RiskCategory.SYSTEM, a.category)
    }

    @Test
    fun verificationFieldIsForbiddenEvenWhenOnlyTheIdSaysSo() {
        val a = ActionRisk.assessTextInput(
            RiskTarget(viewId = "verify_code", editable = true),
            "123456"
        )
        assertEquals(RiskLevel.FORBIDDEN, a.level)
        assertEquals(RiskCategory.CREDENTIAL, a.category)
    }

    @Test
    fun secretInputRefusalTerminatesInsteadOfInvitingRetries() {
        val refusal = ActionResult(
            success = false,
            method = ActionMethod.NONE,
            message = "敏感字段",
            durationMs = 0,
            foregroundPackage = "com.demo",
            needsRefresh = false,
            errorCode = "SECRET_INPUT_REFUSED"
        )
        assertEquals(StopReason.FORBIDDEN, refusal.terminalReason())
    }

    @Test
    fun approvalIsInvalidatedWhenTheSameTargetChangesMeaning() {
        val before = ActionRisk.assessElementAction(label("下一步"), "com.example.shop")
        val after = ActionRisk.assessElementAction(label("立即支付"), "com.example.shop")
        assertTrue(ActionRisk.materiallyChanged(before, after))
        assertFalse(ActionRisk.materiallyChanged(before, before))
    }

    @Test
    fun navigationLabelContainingPasswordIsNotMaskedAsAValue() {
        assertFalse(
            SecretInputGuard.isSensitiveDisplay(
                viewId = null,
                hintText = null,
                text = "忘记密码",
                description = null
            )
        )
        assertTrue(
            SecretInputGuard.isSensitiveDisplay(
                viewId = null,
                hintText = null,
                text = "密码：abc",
                description = null
            )
        )
        assertTrue(
            SecretInputGuard.isSensitiveDisplay(
                viewId = "et_otp_value",
                hintText = null,
                text = null,
                description = null
            )
        )
    }

    @Test
    fun ordinaryPaymentMethodLabelIsNotMaskedAsACredential() {
        assertFalse(
            SecretInputGuard.isSensitiveDisplay(
                viewId = null,
                hintText = null,
                text = "支付方式",
                description = null
            )
        )
        assertTrue(
            SecretInputGuard.isSensitiveDisplay(
                viewId = null,
                hintText = null,
                text = "验证码 123456",
                description = null
            )
        )
    }
}
