package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RainClassroomProfileTest {

    private val rainPackage = "com.xuetangx.ykt"

    private fun homeworkNodes() = listOf(
        testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 1080, 100)),
        testNode(ref = 2, elementId = 2, text = "第1题 1+1=?",
            bounds = ScreenRect(40, 120, 1040, 180)),
        testNode(ref = 3, elementId = 3, text = "A. 1",
            bounds = ScreenRect(40, 190, 500, 230)),
        testNode(ref = 4, elementId = 4, text = "B. 2",
            bounds = ScreenRect(40, 240, 500, 280)),
        testNode(ref = 5, elementId = 5, className = "android.widget.EditText",
            editable = true, bounds = ScreenRect(40, 320, 1040, 390)),
        testNode(ref = 6, elementId = 6, text = "第2题 2+2=?",
            bounds = ScreenRect(40, 520, 1040, 580)),
        testNode(ref = 7, elementId = 7, className = "android.widget.EditText",
            editable = true, bounds = ScreenRect(40, 620, 1040, 700)),
        testNode(ref = 8, elementId = 8, text = "提交作业", clickable = true,
            bounds = ScreenRect(760, 1800, 1040, 1880))
    )

    @Test
    fun officialPackageEnablesModeAndParsesQuestionLayout() {
        val screen = RainClassroomProfile.detect(testSnapshot(homeworkNodes(), foreground = rainPackage))

        assertTrue(screen.detected)
        assertEquals(RainClassroomPage.HOMEWORK, screen.page)
        assertEquals(2, screen.questions.size)
        assertEquals(AssignmentQuestionType.SINGLE_CHOICE, screen.questions[0].type)
        assertEquals(listOf(5), screen.questions[0].inputElementIds)
        assertEquals(AssignmentQuestionType.FILL_BLANK, screen.questions[1].type)
        assertEquals(listOf(7), screen.questions[1].inputElementIds)
        assertEquals(listOf(8), screen.submitControls.map { it.elementId })
    }

    @Test
    fun miniProgramTextNeedsBrandAndHomeworkSignals() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 500, 90)),
            testNode(ref = 2, elementId = 2, text = "作业", bounds = ScreenRect(0, 100, 200, 140)),
            testNode(ref = 3, elementId = 3, text = "第1题 选择题",
                bounds = ScreenRect(0, 160, 1000, 220))
        )
        val screen = RainClassroomProfile.detect(
            testSnapshot(nodes, foreground = "com.tencent.mm")
        )
        assertTrue(screen.detected)
    }

    @Test
    fun brandAloneDoesNotEnableMode() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "雨课堂使用说明",
                bounds = ScreenRect(0, 0, 900, 100))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = "com.android.chrome"))
        assertFalse(screen.detected)
    }

    @Test
    fun submitConfirmationPageIsClassifiedAndHasSubmitControl() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "确认提交",
                bounds = ScreenRect(100, 200, 980, 260)),
            testNode(ref = 2, elementId = 2, text = "提交后不可修改",
                bounds = ScreenRect(100, 300, 980, 360)),
            testNode(ref = 3, elementId = 3, text = "确认提交", clickable = true,
                bounds = ScreenRect(540, 1000, 1000, 1100))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        assertEquals(RainClassroomPage.SUBMIT_CONFIRM, screen.page)
        assertTrue(screen.isSubmitElement(3))
        assertTrue(screen.isSubmitPoint(800, 1050))
    }

    @Test
    fun submitButtonOnAnswerPageDoesNotLookLikeConfirmationDialog() {
        val nodes = homeworkNodes().dropLast(1) + testNode(
            ref = 9, elementId = 9, text = "提交试卷", clickable = true,
            bounds = ScreenRect(760, 1800, 1040, 1880)
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        assertEquals(RainClassroomPage.HOMEWORK, screen.page)
        assertTrue(screen.isSubmitElement(9))
    }

    @Test
    fun bareConfirmButtonIsProtectedWhenSubmitDialogLeavesQuestionBehind() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "第1题 单选题 1+1=?",
                bounds = ScreenRect(40, 120, 1040, 180)),
            testNode(ref = 2, elementId = 2, text = "确认提交",
                bounds = ScreenRect(100, 700, 980, 760)),
            testNode(ref = 3, elementId = 3, text = "确定", clickable = true,
                bounds = ScreenRect(560, 1100, 1000, 1180))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        assertTrue(screen.isSubmitElement(3))
        assertTrue(screen.isSubmitPoint(800, 1140))
    }

    @Test
    fun gradedResultIsNotTreatedAsAnAnsweringPage() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "提交成功",
                bounds = ScreenRect(100, 100, 980, 160)),
            testNode(ref = 2, elementId = 2, text = "得分：95",
                bounds = ScreenRect(100, 200, 980, 260))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        assertEquals(RainClassroomPage.RESULT, screen.page)
        assertFalse(screen.isHomeworkPage)
    }

    @Test
    fun chineseQuestionNumberAndTrueFalseTypeAreRecognised() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "一、判断题 太阳从东边升起。",
                bounds = ScreenRect(40, 120, 1040, 200)),
            testNode(ref = 2, elementId = 2, text = "正确",
                bounds = ScreenRect(40, 220, 500, 270)),
            testNode(ref = 3, elementId = 3, text = "错误",
                bounds = ScreenRect(540, 220, 1000, 270))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        assertEquals(1, screen.questions.single().number)
        assertEquals(AssignmentQuestionType.TRUE_FALSE, screen.questions.single().type)
    }

    @Test
    fun promptContextReportsUnrecordedVisibleQuestions() {
        val screen = RainClassroomProfile.detect(testSnapshot(homeworkNodes(), foreground = rainPackage))
        val context = screen.promptContext(listOf(AnswerEntry("第1题", "2")))
        assertTrue(context.contains("输入框：#5"))
        assertTrue(context.contains("本页尚未登记：第 2 题"))
    }

    private fun mixedCompletionNodes() = listOf(
        testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 1080, 100)),
        testNode(ref = 2, elementId = 2, text = "第1题 2+2=?",
            bounds = ScreenRect(40, 120, 1040, 180)),
        testNode(ref = 3, elementId = 3, className = "android.widget.EditText",
            editable = true, text = "4", bounds = ScreenRect(40, 200, 1040, 260)),
        testNode(ref = 4, elementId = 4, text = "第2题 3+3=?",
            bounds = ScreenRect(40, 400, 1040, 460)),
        testNode(ref = 5, elementId = 5, className = "android.widget.EditText",
            editable = true, bounds = ScreenRect(40, 480, 1040, 540))
    )

    @Test
    fun blankAndFilledInputsAreReportedPerQuestion() {
        val screen = RainClassroomProfile.detect(
            testSnapshot(mixedCompletionNodes(), foreground = rainPackage)
        )
        assertEquals(2, screen.questions.size)
        assertEquals(listOf(3), screen.questions[0].filledInputElementIds)
        assertTrue(screen.questions[0].emptyInputElementIds.isEmpty())
        assertEquals(listOf(5), screen.questions[1].emptyInputElementIds)
        assertTrue(screen.questions[1].filledInputElementIds.isEmpty())
    }

    @Test
    fun completionAuditFindsIncompleteQuestionAndBlankField() {
        val screen = RainClassroomProfile.detect(
            testSnapshot(mixedCompletionNodes(), foreground = rainPackage)
        )
        val audit = screen.audit()!!
        assertEquals(2, audit.totalQuestions)
        assertEquals(1, audit.answeredQuestions)
        assertEquals(listOf(2), audit.incompleteQuestionNumbers)
        assertEquals(listOf(5), audit.blankInputElementIds)
        assertTrue(audit.hasGaps)
        assertEquals("已填/已选 1/2 题 · 待补 第2题 · 空输入框 1 个", audit.summary())

        val context = screen.promptContext(emptyList())
        assertTrue(context.contains("本页 2 题：1 题已填/已选，1 题可能未完成"))
        assertTrue(context.contains("可能未完成：第 2 题"))
        assertTrue(context.contains("空白输入框：#5"))
        assertTrue(context.contains("只补空题和空白输入框，不要覆盖"))
    }

    @Test
    fun hintTextOnEmptyEditTextStillCountsAsBlank() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 1080, 100)),
            testNode(ref = 2, elementId = 2, text = "第1题 填空题",
                bounds = ScreenRect(40, 120, 1040, 180)),
            testNode(ref = 3, elementId = 3, className = "android.widget.EditText",
                editable = true, text = "请输入答案", showingHint = true,
                bounds = ScreenRect(40, 200, 1040, 260))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        assertEquals(listOf(3), screen.questions.single().emptyInputElementIds)
    }

    @Test
    fun unselectedChoiceQuestionIsFlaggedEvenWithoutInputs() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 1080, 100)),
            testNode(ref = 2, elementId = 2, text = "第1题 单选题 2+2=?",
                bounds = ScreenRect(40, 120, 1040, 180)),
            testNode(ref = 3, elementId = 3, text = "A. 3", checkable = true,
                bounds = ScreenRect(40, 200, 500, 260)),
            testNode(ref = 4, elementId = 4, text = "B. 4", checkable = true, checked = true,
                bounds = ScreenRect(40, 280, 500, 340)),
            testNode(ref = 5, elementId = 5, text = "第2题 多选题 选偶数",
                bounds = ScreenRect(40, 500, 1040, 560)),
            testNode(ref = 6, elementId = 6, text = "C. 6", checkable = true,
                bounds = ScreenRect(40, 580, 500, 640)),
            testNode(ref = 7, elementId = 7, text = "D. 7", checkable = true,
                bounds = ScreenRect(40, 660, 500, 720))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        assertEquals(2, screen.questions[0].checkableOptionCount)
        assertEquals(1, screen.questions[0].selectedOptionCount)
        assertEquals(listOf(2), screen.audit()!!.incompleteQuestionNumbers)
        val context = screen.promptContext(emptyList())
        assertTrue(context.contains("选项勾选：1/2"))
        assertTrue(context.contains("选项勾选：0/2（未选）"))
    }

    @Test
    fun fullyFilledPageTellsModelNotToOverwrite() {
        val nodes = homeworkNodes().map { node ->
            when (node.elementId) {
                5 -> node.copy(key = node.key.copy(text = "2"))
                7 -> node.copy(key = node.key.copy(text = "4"))
                else -> node
            }
        }
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))
        val audit = screen.audit()!!
        assertTrue(audit.incompleteQuestionNumbers.isEmpty())
        assertTrue(audit.blankInputElementIds.isEmpty())
        assertFalse(audit.hasGaps)
        val context = screen.promptContext(emptyList())
        assertTrue(context.contains("本页看起来都已填写"))
        assertTrue(context.contains("不要重复输入或覆盖"))
    }

    @Test
    fun explicitSubmitIntentAcceptsRequestsButNotNegationsOrHistory() {
        assertTrue(RainClassroomProfile.hasExplicitSubmitIntent("做完雨课堂作业并提交"))
        assertTrue(RainClassroomProfile.hasExplicitSubmitIntent("直接交卷"))
        assertFalse(RainClassroomProfile.hasExplicitSubmitIntent("做雨课堂作业，不要提交"))
        assertFalse(RainClassroomProfile.hasExplicitSubmitIntent("查看提交记录"))
        assertFalse(RainClassroomProfile.hasExplicitSubmitIntent("提交前帮我检查一下"))
        assertFalse(RainClassroomProfile.hasExplicitSubmitIntent("做完后让我自己提交"))
    }
    @Test
    fun promptContextIncludesCrossScreenProgress() {
        val screen = RainClassroomProfile.detect(
            testSnapshot(mixedCompletionNodes(), foreground = rainPackage)
        )
        val progress = HomeworkProgressSnapshot(
            seenQuestionNumbers = listOf(1, 2, 3),
            completedQuestionNumbers = listOf(3),
            incompleteQuestionNumbers = listOf(1, 2),
            visibleQuestionNumbers = listOf(2),
            pendingElsewhere = listOf(1)
        )
        val context = screen.promptContext(emptyList(), progress)
        assertTrue(context.contains("跨屏作业进度"))
        assertTrue(context.contains("此前看到但不在当前屏的未完成题：第1题"))
        assertTrue(context.contains("当前屏仍未完成：第2题"))
        assertTrue(context.contains("仍待补：第1、2题"))
    }


    @Test
    fun gradedResultPageExtractsWrongQuestionsAndAnswers() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 1080, 100)),
            testNode(ref = 2, elementId = 2, text = "第1题 1+1=?",
                bounds = ScreenRect(40, 120, 1040, 180)),
            testNode(ref = 3, elementId = 3, text = "我的答案：A",
                bounds = ScreenRect(40, 200, 1040, 240)),
            testNode(ref = 4, elementId = 4, text = "正确答案：B",
                bounds = ScreenRect(40, 250, 1040, 290)),
            testNode(ref = 5, elementId = 5, text = "回答错误",
                bounds = ScreenRect(40, 300, 1040, 340)),
            testNode(ref = 6, elementId = 6, text = "第2题 判断：地球是圆的",
                bounds = ScreenRect(40, 420, 1040, 480)),
            testNode(ref = 7, elementId = 7, text = "我的答案：正确",
                bounds = ScreenRect(40, 500, 1040, 540)),
            testNode(ref = 8, elementId = 8, text = "正确答案：正确",
                bounds = ScreenRect(40, 550, 1040, 590)),
            testNode(ref = 9, elementId = 9, text = "回答正确",
                bounds = ScreenRect(40, 600, 1040, 640)),
            testNode(ref = 10, elementId = 10, text = "得分：5分",
                bounds = ScreenRect(40, 650, 1040, 690))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))

        assertEquals(RainClassroomPage.RESULT, screen.page)
        assertEquals(2, screen.gradedQuestions.size)
        val first = screen.gradedQuestions[0]
        assertTrue(first.wrong)
        assertEquals("A", first.yourAnswer)
        assertEquals("B", first.correctAnswer)
        // A bare "正确" option or an "回答正确" verdict must not be mistaken for a wrong answer.
        assertFalse(screen.gradedQuestions[1].wrong)
    }

    @Test
    fun verdictWordsInsidePromptDoNotMarkQuestionWrong() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 1080, 100)),
            testNode(ref = 2, elementId = 2, text = "第1题 答错一题扣2分",
                bounds = ScreenRect(40, 120, 1040, 180)),
            testNode(ref = 3, elementId = 3, text = "正确答案：A",
                bounds = ScreenRect(40, 200, 1040, 240)),
            testNode(ref = 4, elementId = 4, text = "得分：5分",
                bounds = ScreenRect(40, 250, 1040, 290))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))

        assertEquals(RainClassroomPage.RESULT, screen.page)
        assertFalse(screen.gradedQuestions.single().wrong)
    }

    @Test
    fun zeroScoreWithoutExplicitWrongWordStillCountsAsWrong() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, text = "雨课堂", bounds = ScreenRect(0, 0, 1080, 100)),
            testNode(ref = 2, elementId = 2, text = "第3题 2+3=?",
                bounds = ScreenRect(40, 120, 1040, 180)),
            testNode(ref = 3, elementId = 3, text = "正确答案：5",
                bounds = ScreenRect(40, 200, 1040, 240)),
            testNode(ref = 4, elementId = 4, text = "得分：0分",
                bounds = ScreenRect(40, 250, 1040, 290))
        )
        val screen = RainClassroomProfile.detect(testSnapshot(nodes, foreground = rainPackage))

        assertEquals(RainClassroomPage.RESULT, screen.page)
        assertTrue(screen.gradedQuestions.single().wrong)
        assertEquals("5", screen.gradedQuestions.single().correctAnswer)
    }}
