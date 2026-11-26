package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSearchTargetTest {

    @Test
    fun clickableContainerWithSearchTitleIsFound() {
        val searchBar = testNode(
            elementId = 1,
            className = "android.widget.FrameLayout",
            clickable = true,
            bounds = ScreenRect(40, 90, 1040, 150),
            children = listOf(
                testNode(
                    elementId = 2,
                    className = "android.widget.TextView",
                    text = "在设置中搜索",
                    bounds = ScreenRect(126, 93, 350, 145)
                )
            )
        )
        val snapshot = testSnapshot(listOf(searchBar))
        val found = ScreenSearchTarget.findSearchEntry(snapshot)
        assertEquals(1, found?.elementId)
        assertTrue(found?.clickable == true)
    }

    @Test
    fun conversationSearchIconIsExcluded() {
        val icon = testNode(
            elementId = 1,
            className = "android.widget.ImageButton",
            description = "搜索当前对话",
            clickable = true,
            bounds = ScreenRect(350, 189, 387, 226)
        )
        val snapshot = testSnapshot(listOf(icon), foreground = "com.taskwork")
        assertNull(ScreenSearchTarget.findSearchEntry(snapshot))
    }

    @Test
    fun plainEditableWithoutSearchLabelIsNotASearchField() {
        val field = testNode(
            elementId = 1,
            className = "android.widget.EditText",
            hint = "输入消息",
            editable = true,
            bounds = ScreenRect(262, 1829, 910, 1864)
        )
        val snapshot = testSnapshot(listOf(field), foreground = "com.demo")
        assertNull(ScreenSearchTarget.findEditableSearchField(snapshot))
    }
}