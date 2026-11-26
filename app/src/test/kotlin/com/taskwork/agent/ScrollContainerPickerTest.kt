package com.taskwork.agent

import com.taskwork.phone.model.ScrollContainerPicker
import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollContainerPickerTest {

    private val display = ScreenRect(0, 0, 1080, 1920)

    @Test
    fun keepsAWholePageScroller() {
        val page = testNode(
            elementId = 1,
            scrollable = true,
            bounds = ScreenRect(0, 0, 1080, 1700)
        )
        val snapshot = testSnapshot(listOf(page), bounds = display)
        assertEquals(page, ScrollContainerPicker.choosePage(snapshot, page, ScrollDirection.DOWN))
    }

    @Test
    fun liftsAWideShortCardOntoThePageBody() {
        val page = testNode(
            elementId = 1,
            scrollable = true,
            bounds = ScreenRect(0, 0, 1080, 1700)
        )
        val card = testNode(
            elementId = 2,
            scrollable = true,
            bounds = ScreenRect(40, 500, 1040, 900)
        )
        val snapshot = testSnapshot(listOf(page, card), bounds = display)
        assertEquals(page, ScrollContainerPicker.choosePage(snapshot, card, ScrollDirection.DOWN))
    }

    @Test
    fun leavesNarrowInnerListsAlone() {
        val page = testNode(
            elementId = 1,
            scrollable = true,
            bounds = ScreenRect(0, 0, 1080, 1700)
        )
        val innerList = testNode(
            elementId = 2,
            scrollable = true,
            bounds = ScreenRect(100, 600, 600, 1100)
        )
        val snapshot = testSnapshot(listOf(page, innerList), bounds = display)
        assertNull(ScrollContainerPicker.choosePage(snapshot, innerList, ScrollDirection.DOWN))
    }

    @Test
    fun ignoresHorizontalScrollerForVerticalPageTurn() {
        val page = testNode(
            elementId = 1,
            scrollable = true,
            bounds = ScreenRect(0, 0, 1080, 1700)
        )
        val snapshot = testSnapshot(listOf(page), bounds = display)
        assertNull(ScrollContainerPicker.choosePage(snapshot, page, ScrollDirection.RIGHT))
        assertNull(
            ScrollContainerPicker.choosePage(
                snapshot,
                testNode(elementId = 3, scrollable = true, bounds = ScreenRect(20, 300, 1050, 700)),
                ScrollDirection.LEFT
            )
        )
    }

    @Test
    fun picksTheLargestVerticalPageBodyForRecovery() {
        val small = testNode(
            elementId = 1,
            scrollable = true,
            bounds = ScreenRect(0, 300, 1080, 1000)
        )
        val large = testNode(
            elementId = 2,
            scrollable = true,
            bounds = ScreenRect(0, 0, 1080, 1800)
        )
        val snapshot = testSnapshot(listOf(small, large), bounds = display)
        assertEquals(2, ScrollContainerPicker.chooseLargestPage(snapshot)?.elementId)
    }
}