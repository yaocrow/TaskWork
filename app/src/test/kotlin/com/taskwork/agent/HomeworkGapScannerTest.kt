package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeworkGapScannerTest {

    private fun worksheetNodes() = listOf(
        testNode(ref = 1, elementId = 1, text = "第1题 1+1=?",
            bounds = ScreenRect(40, 100, 1040, 160)),
        testNode(ref = 2, elementId = 2, className = "android.widget.EditText",
            editable = true, bounds = ScreenRect(40, 200, 1040, 260)),
        testNode(ref = 3, elementId = 3, text = "第2题 2+2=?",
            bounds = ScreenRect(40, 400, 1040, 460)),
        testNode(ref = 4, elementId = 4, className = "android.widget.EditText",
            editable = true, text = "4", bounds = ScreenRect(40, 500, 1040, 560))
    )

    @Test
    fun blankFieldIsReportedWithItsQuestionNumber() {
        val audit = HomeworkGapScanner.inspect(testSnapshot(worksheetNodes()), "帮我做作业")!!
        assertEquals(2, audit.fieldCount)
        assertEquals(1, audit.filledFieldCount)
        assertEquals(listOf(2), audit.blankElementIds)
        assertEquals(listOf(1), audit.blankQuestionNumbers)
        assertTrue(audit.hasGaps)
        val block = audit.promptBlock()
        assertTrue(block.contains("本地填空核对"))
        assertTrue(block.contains("空白输入框：#2"))
        assertTrue(block.contains("第 1 题"))
        assertTrue(block.contains("不要覆盖"))
    }

    @Test
    fun hintPlaceholderCountsAsBlank() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "第1题 填空题",
                bounds = ScreenRect(40, 100, 1040, 160)),
            testNode(ref = 2, elementId = 2, className = "android.widget.EditText",
                editable = true, text = "请输入答案", showingHint = true,
                bounds = ScreenRect(40, 200, 1040, 260)),
            testNode(ref = 3, elementId = 3, className = "android.widget.EditText",
                editable = true, bounds = ScreenRect(40, 300, 1040, 360))
        )
        val audit = HomeworkGapScanner.inspect(testSnapshot(nodes), "继续答题")!!
        assertEquals(listOf(2, 3), audit.blankElementIds)
    }

    @Test
    fun searchAndChatFieldsAreIgnored() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "第1题 1+1=?",
                bounds = ScreenRect(40, 100, 1040, 160)),
            testNode(ref = 2, elementId = 2, className = "android.widget.EditText",
                editable = true, hint = "搜索题目", bounds = ScreenRect(40, 200, 1040, 260)),
            testNode(ref = 3, elementId = 3, className = "android.widget.EditText",
                editable = true, viewId = "chat_input", bounds = ScreenRect(40, 300, 1040, 360)),
            testNode(ref = 4, elementId = 4, className = "android.widget.EditText",
                editable = true, bounds = ScreenRect(40, 400, 1040, 460))
        )
        val audit = HomeworkGapScanner.inspect(testSnapshot(nodes), "做题")!!
        assertEquals(1, audit.fieldCount)
        assertEquals(listOf(4), audit.blankElementIds)
    }

    @Test
    fun passwordFieldsAreNeverAudited() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "第1题 填空题",
                bounds = ScreenRect(40, 100, 1040, 160)),
            testNode(ref = 2, elementId = 2, className = "android.widget.EditText",
                editable = true, password = true, bounds = ScreenRect(40, 200, 1040, 260)),
            testNode(ref = 3, elementId = 3, className = "android.widget.EditText",
                editable = true, bounds = ScreenRect(40, 300, 1040, 360))
        )
        val audit = HomeworkGapScanner.inspect(testSnapshot(nodes), "考试答题")!!
        assertEquals(1, audit.fieldCount)
        assertFalse(audit.blankElementIds.contains(2))
    }

    @Test
    fun nonHomeworkTaskDoesNotTriggerTheScan() {
        assertNull(HomeworkGapScanner.inspect(testSnapshot(worksheetNodes()), "打开设置"))
    }

    @Test
    fun singleUnlabelledFieldIsNotTreatedAsWorksheet() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, className = "android.widget.EditText",
                editable = true, bounds = ScreenRect(40, 200, 1040, 260))
        )
        assertNull(HomeworkGapScanner.inspect(testSnapshot(nodes), "答题"))
    }

    @Test
    fun fullyFilledWorksheetSaysNotToOverwrite() {
        val nodes = worksheetNodes().map { node ->
            if (node.elementId == 2) node.copy(key = node.key.copy(text = "2")) else node
        }
        val audit = HomeworkGapScanner.inspect(testSnapshot(nodes), "检查作业")!!
        assertFalse(audit.hasGaps)
        assertTrue(audit.summary().contains("全部已填"))
        val block = audit.promptBlock()
        assertTrue(block.contains("不要重复输入或覆盖"))
    }
}
