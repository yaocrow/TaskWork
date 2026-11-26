package com.taskwork.phone

import com.taskwork.agent.testSnapshot
import com.taskwork.phone.model.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchControlResolverTest {

    @Test
    fun `maps a non-clickable search label to its clickable parent`() {
        val label = testNode(
            elementId = 0,
            text = "搜索",
            className = "android.widget.TextView",
            bounds = ScreenRect(880, 90, 990, 150)
        )
        val button = testNode(
            elementId = 7,
            className = "android.widget.LinearLayout",
            bounds = ScreenRect(850, 70, 1020, 170),
            clickable = true,
            children = listOf(label)
        )
        val snapshot = testSnapshot(nodes = listOf(button, label))

        val controls = SearchControlResolver.find(snapshot)

        assertEquals(1, controls.size)
        assertEquals(7, controls[0].actionNode.elementId)
        assertTrue(controls[0].viaClickableAncestor)
    }

    @Test
    fun `ignores the editable search field itself`() {
        val field = testNode(
            elementId = 2,
            className = "android.widget.EditText",
            hint = "搜索课程",
            bounds = ScreenRect(100, 90, 900, 160),
            clickable = true,
            editable = true
        )
        val snapshot = testSnapshot(nodes = listOf(field))

        assertTrue(SearchControlResolver.find(snapshot).isEmpty())
    }

    @Test
    fun `ignores search history and recent-search headings`() {
        val history = testNode(
            elementId = 4,
            text = "搜索历史",
            bounds = ScreenRect(60, 300, 240, 360),
            clickable = true
        )
        val recent = testNode(
            elementId = 5,
            text = "Recent searches",
            bounds = ScreenRect(60, 380, 300, 440),
            clickable = true
        )
        val snapshot = testSnapshot(nodes = listOf(history, recent))

        assertTrue(SearchControlResolver.find(snapshot).isEmpty())
    }

    @Test
    fun `keeps a search-labelled node when no clickable ancestor exists`() {
        val label = testNode(
            elementId = 8,
            text = "搜索",
            className = "android.widget.TextView",
            bounds = ScreenRect(900, 120, 1010, 180)
        )
        val snapshot = testSnapshot(nodes = listOf(label))

        val controls = SearchControlResolver.find(snapshot)

        assertEquals(1, controls.size)
        assertEquals(8, controls[0].actionNode.elementId)
        assertEquals("搜索", controls[0].label)
    }

    @Test
    fun `does not climb into a screen-sized clickable container`() {
        val label = testNode(
            elementId = 0,
            text = "搜索",
            className = "android.widget.TextView",
            bounds = ScreenRect(900, 70, 1010, 130)
        )
        val page = testNode(
            elementId = 1,
            className = "android.widget.FrameLayout",
            bounds = ScreenRect(0, 0, 1080, 1800),
            clickable = true,
            children = listOf(label)
        )
        val snapshot = testSnapshot(nodes = listOf(page, label))

        val controls = SearchControlResolver.find(snapshot)

        assertEquals(1, controls.size)
        assertTrue(!controls[0].viaClickableAncestor)
        assertEquals(0, controls[0].actionNode.elementId)
    }

    @Test
    fun `prefers an exact search button over a longer search help label`() {
        val help = testNode(
            elementId = 9,
            text = "搜索帮助",
            bounds = ScreenRect(40, 300, 260, 360),
            clickable = true
        )
        val button = testNode(
            elementId = 3,
            text = "Search",
            bounds = ScreenRect(900, 100, 1030, 170),
            clickable = true
        )
        val snapshot = testSnapshot(nodes = listOf(help, button))

        val controls = SearchControlResolver.find(snapshot)

        assertEquals(1, controls.size)
        assertEquals(3, controls[0].actionNode.elementId)
    }
}
