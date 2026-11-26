package com.taskwork.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskClickIntentTest {

    @Test
    fun aSingleClickInstructionKeepsTheGuardArmed() {
        assertFalse(TaskClickIntent.requestsRepeatedClick("只点击「点击按钮」一次"))
        assertFalse(TaskClickIntent.requestsRepeatedClick("点击「网络和互联网」"))
        assertFalse(TaskClickIntent.requestsRepeatedClick("点击按钮1次"))
    }

    @Test
    fun anExplicitDoubleClickDisablesTheGuardForTheRun() {
        assertTrue(TaskClickIntent.requestsRepeatedClick("点击「点击按钮」两次"))
        assertTrue(TaskClickIntent.requestsRepeatedClick("连续点击「点击按钮」3次"))
        assertTrue(TaskClickIntent.requestsRepeatedClick("双击「点击按钮」"))
        assertTrue(TaskClickIntent.requestsRepeatedClick("点击按钮，然后再次点击按钮"))
    }

    @Test
    fun aProhibitionDoesNotCountAsARepeatRequest() {
        assertFalse(TaskClickIntent.requestsRepeatedClick("不要重复点击「点击按钮」"))
        assertFalse(TaskClickIntent.requestsRepeatedClick("点击一次，不要点击第二次"))
        assertFalse(TaskClickIntent.requestsRepeatedClick("不要连续点击 3 次"))
    }

    @Test
    fun anExplicitCountIsPreservedForTheTaskBudget() {
        assertEquals(2, TaskClickIntent.requestedRepeatClicks("连续点击「点击按钮」两次"))
        assertEquals(3, TaskClickIntent.requestedRepeatClicks("连续点击「点击按钮」3 次"))
        assertEquals(3, TaskClickIntent.requestedRepeatClicks("click the button 3 times"))
        assertEquals(0, TaskClickIntent.requestedRepeatClicks("只点击「点击按钮」一次"))
    }

    @Test
    fun twoDifferentTargetsDoNotCountAsRepeatingOneTarget() {
        assertFalse(TaskClickIntent.requestsRepeatedClick("点击「网络」，然后点击「蓝牙」"))
    }

    @Test
    fun aRepeatRequestAfterANegatedClauseStillCounts() {
        assertTrue(TaskClickIntent.requestsRepeatedClick("不要点别的，连续点击「点击按钮」两次"))
    }
}