package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollRecoveryTest {

    @Test
    fun picksTheLargestVisibleScrollableNode() {
        val snapshot = testSnapshot(
            listOf(
                testNode(elementId = 1, scrollable = true, bounds = ScreenRect(0, 0, 1080, 400)),
                testNode(elementId = 2, scrollable = true, bounds = ScreenRect(0, 400, 1080, 1800)),
                testNode(elementId = 3, clickable = true, bounds = ScreenRect(0, 0, 1080, 1920))
            )
        )
        assertEquals(2, ScrollRecovery.chooseContainer(snapshot)?.elementId)
    }

    @Test
    fun ignoresOffscreenAndDisabledContainers() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1, scrollable = true,
                    bounds = ScreenRect(0, -2000, 1080, -1000)
                ),
                testNode(elementId = 2, scrollable = true, bounds = ScreenRect(0, 0, 0, 0))
            )
        )
        assertNull(ScrollRecovery.chooseContainer(snapshot))
    }

    @Test
    fun returnsNullWhenNothingScrolls() {
        val snapshot = testSnapshot(listOf(testNode(elementId = 1, bounds = ScreenRect(0, 0, 500, 500))))
        assertNull(ScrollRecovery.chooseContainer(snapshot))
    }
}
