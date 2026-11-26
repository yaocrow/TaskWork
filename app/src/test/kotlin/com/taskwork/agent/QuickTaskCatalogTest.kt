package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTaskCatalogTest {

    @Test
    fun idsAreUniqueAndCatalogIsGeneralPurpose() {
        val ids = QuickTaskCatalog.tasks.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(QuickTaskCatalog.tasks.size >= 6)
        QuickTaskCatalog.tasks.forEach { task ->
            assertTrue(task.title.isNotBlank())
            assertTrue(task.title.length <= 8)
            assertTrue(task.instruction.length in 20..400)
            assertTrue(task.instruction.contains("finish"))
            assertFalse(task.title.contains("作业"))
            assertFalse(task.title.contains("雨课堂"))
        }
    }

    @Test
    fun homeworkSpecificShortcutsAreGone() {
        assertNull(QuickTaskCatalog.byId("homework"))
        assertNull(QuickTaskCatalog.byId("rain_classroom"))
        assertNull(QuickTaskCatalog.byId("resume_homework"))
    }

    @Test
    fun readScreenTaskDoesNotAskForActions() {
        val task = QuickTaskCatalog.byId("read_screen")!!
        assertTrue(task.instruction.contains("不要点击、滚动或输入"))
        assertTrue(task.instruction.contains("finish"))
    }

    @Test
    fun inspectControlsIsReadOnly() {
        val task = QuickTaskCatalog.byId("inspect_controls")!!
        assertTrue(task.instruction.contains("只读"))
        assertFalse(task.instruction.contains("提交"))
    }

    @Test
    fun continueFormNeverOverwritesOrSubmits() {
        val task = QuickTaskCatalog.byId("continue_form")!!
        assertTrue(task.instruction.contains("不要覆盖"))
        assertTrue(task.instruction.contains("不要提交"))
    }

    @Test
    fun auditTaskDoesNotModifyThePage() {
        val task = QuickTaskCatalog.byId("check_missing")!!
        assertTrue(task.instruction.contains("不要修改"))
        assertTrue(task.instruction.contains("不要点击提交"))
    }

    @Test
    fun scrollReadOnlyScrollsAndReads() {
        val task = QuickTaskCatalog.byId("scroll_read")!!
        assertTrue(task.instruction.contains("向下滚动"))
        assertTrue(task.instruction.contains("不要点击操作"))
    }

    @Test
    fun notificationsTaskIsReadOnlyAndUsesSystemNavigation() {
        val task = QuickTaskCatalog.byId("read_notifications")!!
        assertTrue(task.instruction.contains("open_notifications"))
        assertTrue(task.instruction.contains("不要点击通知"))
        assertTrue(task.instruction.contains("不要清除通知"))
    }

    @Test
    fun backTaskPressesBackExactlyOnce() {
        val task = QuickTaskCatalog.byId("go_back")!!
        assertTrue(task.instruction.contains("一次 press_back"))
        assertTrue(task.instruction.contains("不要继续点击"))
    }

    @Test
    fun unknownIdReturnsNull() {
        assertNull(QuickTaskCatalog.byId("nope"))
    }
}
