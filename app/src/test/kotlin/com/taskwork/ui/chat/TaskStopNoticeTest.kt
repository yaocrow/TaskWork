package com.taskwork.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskStopNoticeTest {
    @Test
    fun stoppingNoticeUsesRunSummary() {
        assertEquals(
            "任务已被用户停止",
            TaskStopNotice.resolveAfterEnd(TaskStopNotice.STOPPING, "任务已被用户停止")
        )
    }

    @Test
    fun stoppingNoticeFallsBackWhenSummaryMissing() {
        assertEquals(TaskStopNotice.STOPPED, TaskStopNotice.resolveAfterEnd(TaskStopNotice.STOPPING, null))
        assertEquals(TaskStopNotice.STOPPED, TaskStopNotice.resolveAfterEnd(TaskStopNotice.STOPPING, "   "))
    }

    @Test
    fun unrelatedNoticeIsPreserved() {
        assertEquals("已自动接管手机执行：打开设置", TaskStopNotice.resolveAfterEnd("已自动接管手机执行：打开设置", "完成"))
    }

    @Test
    fun nullNoticeOnlyFillsFromSummaryAtEnd() {
        assertEquals("任务已完成", TaskStopNotice.resolveAfterEnd(null, "任务已完成"))
        assertNull(TaskStopNotice.resolveAfterEnd(null, null))
    }
}