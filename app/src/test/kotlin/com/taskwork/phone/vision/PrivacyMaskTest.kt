package com.taskwork.phone.vision

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyMaskTest {

    private fun snapshotOf(nodes: List<com.taskwork.phone.model.ScreenNode>): ScreenSnapshot =
        ScreenSnapshot(
            screenId = "test",
            generation = 1,
            foregroundPackage = "com.example",
            orientation = 0,
            displayBounds = ScreenRect(0, 0, 1080, 2400),
            windows = emptyList(),
            flatNodes = nodes,
            truncated = false,
            nodeLimitReached = false,
            keyboardShown = false,
            capturedAtUptime = 0L
        )

    @Test
    fun masksPasswordFlagRegardlessOfKeywords() {
        val node = testNode(editable = true, password = true, bounds = ScreenRect(0, 100, 500, 200))
        assertTrue(PrivacyMask.isSecretField(node))
        val regions = PrivacyMask.regionsOf(snapshotOf(listOf(node)))
        assertEquals(1, regions.size)
        assertEquals(ScreenRect(0, 100, 500, 200), regions.first())
    }

    @Test
    fun masksEditableFieldWithSecretHint() {
        val node = testNode(editable = true, hint = "请输入密码", bounds = ScreenRect(0, 200, 500, 260))
        assertTrue(PrivacyMask.isSecretField(node))
        assertEquals(1, PrivacyMask.regionsOf(snapshotOf(listOf(node))).size)
    }

    @Test
    fun masksEditableVerificationCodeId() {
        val node = testNode(editable = true, viewId = "com.app:id/otp_input")
        assertTrue(PrivacyMask.isSecretField(node))
    }

    @Test
    fun doesNotMaskPlainLabelMentioningPayment() {
        // A non-editable label such as "支付方式" is not a credential and must stay visible.
        val node = testNode(editable = false, text = "支付方式", bounds = ScreenRect(0, 0, 300, 80))
        assertFalse(PrivacyMask.isSecretField(node))
        assertEquals(0, PrivacyMask.regionsOf(snapshotOf(listOf(node))).size)
    }

    @Test
    fun doesNotMaskOrdinaryEditableSearchBox() {
        val node = testNode(editable = true, hint = "搜索商品")
        assertFalse(PrivacyMask.isSecretField(node))
    }

    @Test
    fun masksCredentialTextDisplayedInPlainTextView() {
        // OTP shown in a non-editable TextView is still a credential and must be blacked out
        // before the screenshot is uploaded.
        val node = testNode(
            editable = false,
            text = "验证码 123456",
            bounds = ScreenRect(0, 300, 700, 380)
        )
        assertTrue(PrivacyMask.isSensitiveNode(node))
        assertEquals(1, PrivacyMask.regionsOf(snapshotOf(listOf(node))).size)
    }

    @Test
    fun keepsOrdinaryPaymentLabelVisible() {
        val node = testNode(editable = false, text = "支付方式")
        assertFalse(PrivacyMask.isSensitiveNode(node))
    }
    @Test
    fun mergesOverlappingRegions() {
        val a = ScreenRect(0, 0, 200, 200)
        val b = ScreenRect(100, 100, 300, 300)
        val merged = PrivacyMask.mergeOverlapping(listOf(a, b))
        assertEquals(1, merged.size)
        assertEquals(ScreenRect(0, 0, 300, 300), merged.first())
    }

    @Test
    fun keepsDisjointRegionsSeparate() {
        val a = ScreenRect(0, 0, 100, 100)
        val b = ScreenRect(500, 500, 600, 600)
        assertEquals(2, PrivacyMask.mergeOverlapping(listOf(a, b)).size)
    }

    @Test
    fun mapsScreenRectIntoImageSpace() {
        // Screen is 1080 wide, image 540 wide -> factor 0.5
        val r = PrivacyMask.toImageRect(ScreenRect(200, 400, 600, 800), 0.5f, 0.5f, 540, 1200)
        assertEquals(ScreenRect(100, 200, 300, 400), r)
    }

    @Test
    fun clampsRectToImageBounds() {
        val r = PrivacyMask.toImageRect(ScreenRect(-50, -50, 2000, 3000), 1f, 1f, 1080, 2400)
        assertEquals(ScreenRect(0, 0, 1080, 2400), r)
    }
}
