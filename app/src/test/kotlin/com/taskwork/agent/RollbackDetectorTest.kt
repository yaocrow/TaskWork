package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RollbackDetectorTest {

    private val snapshot = testSnapshot(
        listOf(
            testNode(elementId = 1, text = "提交作业", clickable = true),
            testNode(elementId = 2, text = "下一题", clickable = true),
            testNode(elementId = 3, text = "Send", clickable = true),
            testNode(elementId = 4, text = "查看详情", clickable = true)
        )
    )

    @Test
    fun recognisesIrreversibleLabels() {
        assertTrue(RollbackDetector.isIrreversible("提交作业"))
        assertTrue(RollbackDetector.isIrreversible("确认支付"))
        assertTrue(RollbackDetector.isIrreversible("Delete account"))
        assertTrue(!RollbackDetector.isIrreversible("下一题"))
        assertTrue(!RollbackDetector.isIrreversible("查看详情"))
    }

    @Test
    fun labelsOnlyIrreversibleClicks() {
        assertEquals("提交作业", RollbackDetector.labelFor(snapshot, AgentAction.Click(null, 1)))
        assertEquals("Send", RollbackDetector.labelFor(snapshot, AgentAction.Click(null, 3)))
        assertNull(RollbackDetector.labelFor(snapshot, AgentAction.Click(null, 2)))
        assertNull(RollbackDetector.labelFor(snapshot, AgentAction.Click(null, 4)))
    }

    @Test
    fun coordinateAndTextActionsHaveNoMarker() {
        assertNull(RollbackDetector.labelFor(snapshot, AgentAction.Tap(null, 10, 20)))
        assertNull(RollbackDetector.labelFor(snapshot, AgentAction.InputText(null, 1, "答案")))
        // Unknown element id.
        assertNull(RollbackDetector.labelFor(snapshot, AgentAction.Click(null, 99)))
    }

    @Test
    fun longLabelsAreTruncated() {
        val long = testSnapshot(
            listOf(testNode(elementId = 1, text = "提交" + "很长的说明".repeat(20), clickable = true))
        )
        val label = RollbackDetector.labelFor(long, AgentAction.Click(null, 1))!!
        assertTrue(label.length <= 24)
        assertTrue(label.startsWith("提交"))
    }

    @Test
    fun offscreenLabelsStillMatchBecauseOnlyTheLabelMatters() {
        val far = testSnapshot(
            listOf(
                testNode(
                    elementId = 1, text = "发送", clickable = true,
                    bounds = ScreenRect(0, -300, 100, -200)
                )
            )
        )
        assertEquals("发送", RollbackDetector.labelFor(far, AgentAction.Click(null, 1)))
    }
}
