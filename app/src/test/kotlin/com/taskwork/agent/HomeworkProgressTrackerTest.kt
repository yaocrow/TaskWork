package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeworkProgressTrackerTest {

    private fun question(
        number: Int,
        blankInputs: List<Int> = emptyList(),
        inputs: List<Int> = emptyList(),
        checkable: Int = 0,
        selected: Int = 0
    ) = AssignmentQuestion(
        number = number,
        type = AssignmentQuestionType.FILL_BLANK,
        prompt = "第${number}题",
        options = emptyList(),
        inputElementIds = inputs,
        emptyInputElementIds = blankInputs,
        checkableOptionCount = checkable,
        selectedOptionCount = selected
    )

    private fun screen(
        vararg questions: AssignmentQuestion,
        page: RainClassroomPage = RainClassroomPage.HOMEWORK
    ) = RainClassroomScreen(
        detected = true,
        foregroundPackage = "com.xuetangx.ykt",
        page = page,
        questions = questions.toList(),
        submitControls = emptyList()
    )

    @Test
    fun blankQuestionStaysPendingAfterScrollingAway() {
        val tracker = HomeworkProgressTracker()
        tracker.observe(
            screen(question(1, blankInputs = listOf(11), inputs = listOf(11))),
            stepNo = 1
        )

        val snapshot = tracker.observe(
            screen(
                question(2, blankInputs = listOf(22), inputs = listOf(22)),
                question(3, inputs = listOf(33))
            ),
            stepNo = 4
        )!!

        assertEquals(listOf(1, 2, 3), snapshot.seenQuestionNumbers)
        assertEquals(listOf(3), snapshot.completedQuestionNumbers)
        assertEquals(listOf(1, 2), snapshot.incompleteQuestionNumbers)
        assertEquals(listOf(1), snapshot.pendingElsewhere)
        assertEquals("已见 3 题 · 完成 1 · 待补 第1、2题", snapshot.summary())
        val block = snapshot.promptBlock()
        assertTrue(block.contains("跨屏作业进度"))
        assertTrue(block.contains("此前看到但不在当前屏的未完成题：第1题"))
        assertTrue(block.contains("当前屏仍未完成：第2题"))
        assertTrue(block.contains("向上滚动"))
    }

    @Test
    fun fillingAQuestionClearsItFromPending() {
        val tracker = HomeworkProgressTracker()
        tracker.observe(
            screen(question(1, blankInputs = listOf(11), inputs = listOf(11))),
            stepNo = 1
        )
        val snapshot = tracker.observe(screen(question(1, inputs = listOf(11))), stepNo = 2)!!

        assertTrue(snapshot.completedQuestionNumbers.contains(1))
        assertFalse(snapshot.hasPending)
        assertEquals("已见 1 题 · 完成 1 · 已见题目全部完成", snapshot.summary())
        assertTrue(snapshot.promptBlock().contains("继续向下滚动"))
    }

    @Test
    fun questionThatBecomesBlankAgainIsPendingAgain() {
        val tracker = HomeworkProgressTracker()
        tracker.observe(screen(question(1, inputs = listOf(11))), stepNo = 1)
        val snapshot = tracker.observe(
            screen(question(1, blankInputs = listOf(11), inputs = listOf(11))),
            stepNo = 2
        )!!

        assertEquals(listOf(1), snapshot.incompleteQuestionNumbers)
        assertTrue(snapshot.hasPending)
    }

    @Test
    fun unselectedChoiceGroupCountsAsIncomplete() {
        val tracker = HomeworkProgressTracker()
        val snapshot = tracker.observe(
            screen(question(1, checkable = 4, selected = 0)),
            stepNo = 1
        )!!

        assertEquals(listOf(1), snapshot.incompleteQuestionNumbers)
    }

    @Test
    fun answeredChoiceGroupCountsAsComplete() {
        val tracker = HomeworkProgressTracker()
        val snapshot = tracker.observe(
            screen(question(1, checkable = 4, selected = 1)),
            stepNo = 1
        )!!

        assertTrue(snapshot.completedQuestionNumbers.contains(1))
    }

    @Test
    fun leavingRainClassroomDoesNotEraseProgress() {
        val tracker = HomeworkProgressTracker()
        tracker.observe(
            screen(question(1, blankInputs = listOf(11), inputs = listOf(11))),
            stepNo = 1
        )
        val snapshot = tracker.observe(
            screen(page = RainClassroomPage.HOME),
            stepNo = 2
        )!!

        assertEquals(listOf(1), snapshot.seenQuestionNumbers)
        assertEquals(listOf(1), snapshot.pendingElsewhere)
    }

    @Test
    fun submitConfirmWithoutQuestionsKeepsPendingList() {
        val tracker = HomeworkProgressTracker()
        tracker.observe(
            screen(question(2, blankInputs = listOf(21), inputs = listOf(21))),
            stepNo = 3
        )
        val snapshot = tracker.observe(
            screen(page = RainClassroomPage.SUBMIT_CONFIRM),
            stepNo = 8
        )!!

        assertEquals(listOf(2), snapshot.pendingElsewhere)
        assertTrue(snapshot.promptBlock().contains("提交前必须先把这些题补完"))
    }

    @Test
    fun nothingTrackedProducesNoSummary() {
        val tracker = HomeworkProgressTracker()
        assertNull(tracker.snapshot())
        assertNull(tracker.observe(screen(page = RainClassroomPage.HOME), 1))
    }

    @Test
    fun longPendingListIsCompacted() {
        val tracker = HomeworkProgressTracker()
        val questions = (1..15).map {
            question(it, blankInputs = listOf(100 + it), inputs = listOf(100 + it))
        }
        val snapshot = tracker.observe(screen(*questions.toTypedArray()), 1)!!
        val summary = snapshot.summary()!!
        assertTrue(summary.contains("等 15 题"))
    }

    @Test
    fun restoredCheckpointSeedsPendingQuestions() {
        val tracker = HomeworkProgressTracker()
        tracker.restore(
            HomeworkCheckpoint(
                conversationId = 1L,
                savedAt = System.currentTimeMillis(),
                taskHint = "雨课堂作业",
                seenQuestionNumbers = listOf(1, 2, 3),
                completedQuestionNumbers = listOf(3),
                answers = listOf(AnswerEntry("第3题", "C"))
            )
        )
        val snapshot = tracker.snapshot()!!
        assertEquals(listOf(1, 2), snapshot.incompleteQuestionNumbers)
        assertTrue(snapshot.restoredFromCheckpoint)
        assertTrue(snapshot.summary()!!.startsWith("已恢复断点 · "))
        assertTrue(snapshot.promptBlock().contains("来自上次未完成任务"))
    }

    @Test
    fun liveObservationAfterRestoreStillWins() {
        val tracker = HomeworkProgressTracker()
        tracker.restore(
            HomeworkCheckpoint(
                conversationId = 1L,
                savedAt = System.currentTimeMillis(),
                taskHint = "雨课堂作业",
                seenQuestionNumbers = listOf(1),
                completedQuestionNumbers = emptyList()
            )
        )
        val snapshot = tracker.observe(screen(question(1, inputs = listOf(11))), stepNo = 2)!!
        assertTrue(snapshot.completedQuestionNumbers.contains(1))
        assertTrue(snapshot.restoredFromCheckpoint)
    }

}
