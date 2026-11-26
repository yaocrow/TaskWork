package com.taskwork.agent

import com.taskwork.phone.actuator.ActionMethod
import com.taskwork.phone.actuator.ActionResult
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPlanTest {

    private val demoTask =
        "打开TaskWork操控测试目标，点击按钮一次，在普通文本输入框输入“TaskWork”，然后滚动到列表条目12"

    @Test
    fun splitsTheTaskIntoOrderedKinds() {
        val plan = TaskPlan.parse(demoTask)
        val next = plan.nextClause()
        assertEquals(TaskPlan.Kind.OPEN, next!!.kind)
        assertEquals("TaskWork操控测试目标", next.target)
        val numbered = plan.promptBlock()!!
            .lines()
            .count { it.trim().matches(Regex("""\d+\.\s*【.*""")) }
        assertEquals(4, numbered)
    }

    @Test
    fun extractsTheScrollTargetAndInputLiteral() {
        val plan = TaskPlan.parse(demoTask)
        // The ledger is stateful, so inspect the parsed clauses through the prompt block.
        val prompt = plan.promptBlock()!!
        assertTrue(prompt.contains("滚动到列表条目12"))
        assertTrue(prompt.contains("输入“TaskWork”"))
    }

    @Test
    fun turnsAGenericSwipeIntoACheckedScroll() {
        val plan = TaskPlan.parse(demoTask)
        // Advance the ledger to the scroll clause as the earlier steps complete.
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "按钮"), success(), emptyObservation())
        plan.onAction(AgentAction.InputText(null, 5, "TaskWork"), success(), emptyObservation())
        val swipe = AgentAction.Swipe(null, 540, 480, 540, 1440, 400)
        val guarded = plan.guard(swipe, emptyObservation())
        val scroll = guarded as AgentAction.ScrollToText
        assertEquals("列表条目12", scroll.text)
        assertEquals(com.taskwork.phone.model.ScrollDirection.UP, scroll.direction)
    }

    @Test
    fun aVisibleTargetIsNotScrolledAgain() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "按钮"), success(), emptyObservation())
        plan.onAction(AgentAction.InputText(null, 5, "TaskWork"), success(), emptyObservation())
        val observation = testObservation(
            listOf(
                testNode(
                    elementId = 8,
                    text = "列表条目 12",
                    clickable = true,
                    bounds = ScreenRect(0, 900, 1080, 980)
                )
            )
        )
        val swipe = AgentAction.Swipe(null, 540, 480, 540, 1440, 400)
        assertTrue(plan.guard(swipe, observation) === swipe)
    }

    @Test
    fun refreshMarksAnInputClauseWhenTheFieldAlreadyHasTheLiteral() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "按钮"), success(), emptyObservation())
        val observation = testObservation(
            listOf(
                testNode(
                    elementId = 5,
                    className = "android.widget.EditText",
                    text = "TaskWork",
                    editable = true,
                    bounds = ScreenRect(0, 300, 1080, 380)
                )
            )
        )
        plan.refresh(observation)
        assertTrue(plan.promptBlock(), plan.nextClause()!!.kind == TaskPlan.Kind.SCROLL)
    }

    @Test
    fun manualLauncherTapMarksAnOpenClauseEvenWhenOpenAppFailed() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(
            AgentAction.TapText(null, "TaskWork操控测试目标"),
            success(foregroundPackage = "com.taskwork.demotarget"),
            emptyObservation()
        )
        assertEquals(TaskPlan.Kind.CLICK, plan.nextClause()!!.kind)
    }

    @Test
    fun inputCanCompleteOutOfOrderBeforeClickIsMarked() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(AgentAction.InputText(null, 14, "TaskWork"), success(), emptyObservation())
        // The open clause is still pending, but the input clause must not be repeated later.
        assertEquals(TaskPlan.Kind.OPEN, plan.nextClause()!!.kind)
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "按钮"), success(), emptyObservation())
        assertEquals(TaskPlan.Kind.SCROLL, plan.nextClause()!!.kind)
    }

    @Test
    fun successfulOpenMarksTheFirstClause() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        assertEquals(TaskPlan.Kind.CLICK, plan.nextClause()!!.kind)
    }

    @Test
    fun inputFocusAfterADoneClickUsesTouchFirstClick() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "点击按钮"), success(), emptyObservation())
        val observation = testObservation(
            listOf(
                testNode(
                    elementId = 5,
                    className = "android.widget.EditText",
                    editable = true,
                    bounds = ScreenRect(0, 300, 1080, 380)
                )
            )
        )
        val focus = plan.guard(AgentAction.TapText(null, "输入框"), observation) as AgentAction.Click
        assertEquals(5, focus.elementId)
        assertFalse(focus.semantic)
    }

    @Test
    fun anExplicitRepeatTaskDoesNotFinishAfterTheFirstMatchingClick() {
        val plan = TaskPlan.parse("打开设置，然后再次点击「点击按钮」")
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "点击按钮"), success(), emptyObservation())
        val second = plan.guard(AgentAction.TapText(null, "点击按钮"), emptyObservation())
        val repeated = second as AgentAction.TapText
        assertEquals("点击按钮", repeated.text)
        plan.onAction(repeated, success(), emptyObservation())
        val third = plan.guard(AgentAction.TapText(null, "点击按钮"), emptyObservation())
        assertTrue("a third tap must finish, not loop", third is AgentAction.Finish)
    }

    @Test
    fun aPrematureFinishIsRewrittenIntoTheRemainingRepeatClicks() {
        val plan = TaskPlan.parse("打开设置，然后连续点击「列表条目 1」两次")
        assertEquals(2, com.taskwork.phone.TaskClickIntent.requestedRepeatClicks("打开设置，然后连续点击「列表条目 1」两次"))
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "列表条目 1"), success(), emptyObservation())

        val observation = testObservation(
            listOf(
                testNode(
                    elementId = 18,
                    text = "列表条目 1",
                    clickable = true,
                    bounds = ScreenRect(0, 700, 1080, 780)
                )
            )
        )
        val guarded = plan.guard(
            AgentAction.Finish(null, "已点击列表条目一次，任务完成"),
            observation
        )
        assertTrue("guarded=$guarded", guarded is AgentAction.TapText)
        val next = guarded as AgentAction.TapText
        assertEquals("列表条目 1", next.text)
    }
    @Test
    fun aTrailingReportClauseDoesNotKeepAFinishedRepeatRunning() {
        val plan = TaskPlan.parse(
            "打开设置，然后连续点击「列表条目 1」两次。" +
                "完成后读取并确认页面上的列表点击次数为 2，并把实际看到的点击次数作为结论返回。"
        )
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "列表条目 1"), success(), emptyObservation())
        val second = plan.guard(AgentAction.TapText(null, "列表条目 1"), emptyObservation())
        plan.onAction(second, success(), emptyObservation())

        val wait = plan.guard(AgentAction.Wait(null, 500), emptyObservation())
        assertTrue("a report clause must not delay the final verification", wait is AgentAction.Finish)
    }
    @Test
    fun anExplicitThreeClickTaskAllowsThreeThenFinishesOnTheFourth() {
        val plan = TaskPlan.parse("打开设置，然后连续点击「点击按钮」3次")
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "点击按钮"), success(), emptyObservation())
        repeat(2) {
            val next = plan.guard(AgentAction.TapText(null, "点击按钮"), emptyObservation())
            assertTrue("the requested repeat must run", next is AgentAction.TapText)
            plan.onAction(next, success(), emptyObservation())
        }
        val fourth = plan.guard(AgentAction.TapText(null, "点击按钮"), emptyObservation())
        assertTrue("a fourth tap must finish, not loop", fourth is AgentAction.Finish)
    }

    @Test
    fun anExplicitRepeatWithATrailingConfirmationFinishesAfterTheLastClick() {
        val plan = TaskPlan.parse(
            "打开设置，然后连续点击「列表条目 1」两次。完成后确认页面上的列表点击次数为 2。"
        )
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "列表条目 1"), success(), emptyObservation())

        val second = plan.guard(AgentAction.TapText(null, "列表条目 1"), emptyObservation())
        assertTrue("the requested second click must run", second is AgentAction.TapText)
        plan.onAction(second, success(), emptyObservation())

        assertNull(
            "the trailing confirmation is verified after the task finishes, not another action",
            plan.nextClause()
        )
        val wait = plan.guard(AgentAction.Wait(null, 500), emptyObservation())
        assertTrue("waiting after the last click must finish", wait is AgentAction.Finish)
        val third = plan.guard(AgentAction.TapText(null, "列表条目 1"), emptyObservation())
        assertTrue("a third tap must finish, not wait or loop", third is AgentAction.Finish)
    }
    @Test
    fun aRepeatedClickAfterTheOnlyClickClauseIsRewrittenToTheNextScroll() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "点击按钮"), success(), emptyObservation())
        plan.onAction(AgentAction.InputText(null, 5, "TaskWork"), success(), emptyObservation())
        val repeated = AgentAction.TapText(null, "点击按钮")
        val guarded = plan.guard(repeated, emptyObservation())
        val scroll = guarded as AgentAction.ScrollToText
        assertEquals("列表条目12", scroll.text)
    }

    @Test
    fun aRepeatedClickWhenEverythingIsDoneFinishesInsteadOfClickingAgain() {
        val plan = TaskPlan.parse("打开计算器，点击按钮一次")
        plan.onAction(AgentAction.OpenApp(null, "计算器"), success(), emptyObservation())
        plan.onAction(AgentAction.TapText(null, "按钮"), success(), emptyObservation())
        val guarded = plan.guard(AgentAction.TapText(null, "按钮"), emptyObservation())
        assertTrue(guarded is AgentAction.Finish)
    }

    @Test
    fun aRepeatedOpenWhenEverythingIsDoneFinishesInsteadOfLaunchingAgain() {
        val plan = TaskPlan.parse("打开计算器")
        plan.onAction(AgentAction.OpenApp(null, "计算器"), success(), emptyObservation())
        val guarded = plan.guard(AgentAction.OpenApp(null, "计算器"), emptyObservation())
        assertTrue(guarded is AgentAction.Finish)
    }

    @Test
    fun aRepeatedOpenWithPendingWorkWaitsInsteadOfStealingFocus() {
        val plan = TaskPlan.parse("打开计算器，点击加号")
        plan.onAction(AgentAction.OpenApp(null, "计算器"), success(), emptyObservation())
        val guarded = plan.guard(AgentAction.OpenApp(null, "计算器"), emptyObservation())
        assertTrue(guarded is AgentAction.Wait)
    }

    @Test
    fun anEnglishOpenOnlyRequestIsASingleOpenClause() {
        val plan = TaskPlan.parse("Open TaskWork Demo Target Extra")
        assertTrue(plan.isOnlyOpenRequest())
    }

    @Test
    fun promptNamesTheCurrentSubgoalAndWarnsAgainstRepeats() {
        val plan = TaskPlan.parse(demoTask)
        plan.onAction(AgentAction.OpenApp(null, "TaskWork操控测试目标"), success(), emptyObservation())
        val prompt = plan.promptBlock()!!
        assertTrue(prompt.contains("【已完成】"))
        assertTrue(prompt.contains("当前子目标"))
        assertTrue(prompt.contains("不要重复"))
    }

    @Test
    fun repeatIsReadyForImmediateVerificationOnlyAfterAllClausesDone() {
        val plan = TaskPlan.parse(
            "打开设置，然后连续点击「列表条目 1」两次。完成后确认页面上的列表点击次数为 2。"
        )
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        plan.onAction(
            AgentAction.TapText(null, "列表条目 1"),
            success(),
            emptyObservation()
        )
        assertFalse(
            "one of two requested clicks is not ready",
            plan.isReadyToVerifyAfterRepeat()
        )
        plan.onAction(
            plan.guard(AgentAction.TapText(null, "列表条目 1"), emptyObservation()),
            success(),
            emptyObservation()
        )
        assertTrue(
            "both clicks and the trailing confirmation are done",
            plan.isReadyToVerifyAfterRepeat()
        )
    }

    @Test
    fun repeatIsNotReadyForImmediateVerificationWhileInputRemains() {
        val plan = TaskPlan.parse(
            "打开设置，连续点击「按钮」两次，然后在普通文本框输入 TaskWork"
        )
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        repeat(2) {
            plan.onAction(
                plan.guard(AgentAction.TapText(null, "按钮"), emptyObservation()),
                success(),
                emptyObservation()
            )
        }
        assertFalse(
            "a pending input clause must keep the run open",
            plan.isReadyToVerifyAfterRepeat()
        )
    }
    @Test
    fun realListTaskReadinessSurvivesCoordinateFirstClick() {
        val plan = TaskPlan.parse(
            "打开 TaskWork 操控测试目标，然后连续点击「列表条目 1」两次。完成后确认页面上的列表点击次数为 2。"
        )
        plan.onAction(AgentAction.OpenApp(null, "TaskWork 操控测试目标"), success(), emptyObservation())
        val coordinateObservation = testObservation(
            listOf(
                testNode(
                    elementId = 3,
                    text = "列表条目 1",
                    clickable = true,
                    bounds = ScreenRect(0, 700, 1080, 760)
                )
            )
        )
        plan.onAction(AgentAction.Tap(null, 28, 720), success(), coordinateObservation)
        assertFalse(plan.isReadyToVerifyAfterRepeat())
        plan.onAction(
            plan.guard(AgentAction.TapText(null, "列表条目 1"), emptyObservation()),
            success(),
            emptyObservation()
        )
        assertTrue(plan.isReadyToVerifyAfterRepeat())
    }
    @Test
    fun unrelatedTapDoesNotConsumeRepeatBudget() {
        val plan = TaskPlan.parse("打开设置，连续点击「列表条目 1」两次，然后返回首页")
        val targetObservation = testObservation(
            listOf(
                testNode(
                    elementId = 2,
                    text = "列表条目 1",
                    clickable = true,
                    bounds = ScreenRect(0, 300, 1080, 360)
                )
            )
        )
        val otherObservation = testObservation(
            listOf(
                testNode(
                    elementId = 4,
                    text = "清除按钮",
                    clickable = true,
                    bounds = ScreenRect(0, 400, 300, 460)
                )
            )
        )
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        plan.onAction(
            AgentAction.TapText(null, "列表条目 1"),
            success(),
            targetObservation
        )
        plan.onAction(AgentAction.TapText(null, "清除按钮"), success(), otherObservation)
        assertTrue(
            "an unrelated tap must not spend the second repeat click",
            plan.repeatDebugState().contains("accepted=1 ")
        )
        assertFalse(plan.isReadyToVerifyAfterRepeat())
        plan.onAction(
            plan.guard(AgentAction.TapText(null, "列表条目 1"), targetObservation),
            success(),
            targetObservation
        )
        assertTrue(plan.repeatDebugState().contains("accepted=2 "))
        assertFalse(
            "a pending trailing action still belongs to the user's request",
            plan.isReadyToVerifyAfterRepeat()
        )
    }

    private fun success(foregroundPackage: String = "com.demo") = ActionResult(
        success = true,
        method = ActionMethod.NONE,
        message = "ok",
        durationMs = 0,
        foregroundPackage = foregroundPackage,
        needsRefresh = false
    )

    private fun emptyObservation() = testObservation(emptyList())
    @Test
    fun repeatReadinessDoesNotIgnoreARealSearchClause() {
        val plan = TaskPlan.parse("打开设置，搜索 Wi-Fi，然后连续点击「按钮」两次")
        plan.onAction(AgentAction.OpenApp(null, "设置"), success(), emptyObservation())
        repeat(2) {
            plan.onAction(
                plan.guard(AgentAction.TapText(null, "按钮"), emptyObservation()),
                success(),
                emptyObservation()
            )
        }
        assertFalse(
            "a pending search clause is still part of the user's request",
            plan.isReadyToVerifyAfterRepeat()
        )
        plan.onAction(AgentAction.PressEnter(null), success(), emptyObservation())
        assertTrue(
            "after the search is submitted, only the repeated clicks and verifier remain",
            plan.isReadyToVerifyAfterRepeat()
        )
    }
    @Test
    fun exposesTheRepeatedClickTargetForLocalVerification() {
        val plan = TaskPlan.parse("打开 TaskWork 操控测试目标，然后连续点击「列表条目 1」两次。完成后确认列表点击次数为 2。")
        assertEquals("列表条目 1", plan.repeatTargetLabel())
    }
}
