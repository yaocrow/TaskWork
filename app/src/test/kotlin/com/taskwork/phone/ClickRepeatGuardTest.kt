package com.taskwork.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickRepeatGuardTest {

    private val button = ClickRepeatGuard.Site(
        packageName = "com.taskwork.demotarget",
        viewId = null,
        className = "android.view.View",
        left = 20,
        top = 110,
        right = 1900,
        bottom = 210
    )

    @Test
    fun sameSiteWithinWindowIsSuppressed() {
        val guard = ClickRepeatGuard()
        guard.rememberUnchanged(button, 1000L)
        assertTrue(guard.shouldSuppress(button, 2500L))
    }

    @Test
    fun exactWindowBoundaryIsSuppressed() {
        val guard = ClickRepeatGuard()
        guard.rememberUnchanged(button, 1000L)
        assertTrue(guard.shouldSuppress(button, 11_000L))
    }

    @Test
    fun expiredWindowIsNotSuppressed() {
        val guard = ClickRepeatGuard()
        guard.rememberUnchanged(button, 1000L)
        assertFalse(guard.shouldSuppress(button, 11_001L))
    }

    @Test
    fun differentSiteClearsTheGuard() {
        val guard = ClickRepeatGuard()
        guard.rememberUnchanged(button, 1000L)
        val other = button.copy(left = button.left + 100)
        assertFalse(guard.shouldSuppress(other, 1500L))
        assertFalse(guard.shouldSuppress(button, 1501L))
    }

    @Test
    fun clearAllowsTheSameSiteAgain() {
        val guard = ClickRepeatGuard()
        guard.rememberUnchanged(button, 1000L)
        guard.clear()
        assertFalse(guard.shouldSuppress(button, 1001L))
    }

    @Test
    fun aChangedPageCanArmASecondSiteAfterReset() {
        val guard = ClickRepeatGuard()
        guard.rememberUnchanged(button, 1000L)
        val next = button.copy(top = 400, bottom = 500)
        assertFalse(guard.shouldSuppress(next, 1200L))
        guard.rememberUnchanged(next, 1250L)
        assertTrue(guard.shouldSuppress(next, 3000L))
    }

    @Test
    fun aSingleClickTaskKeepsTheGuardArmed() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("只点击「点击按钮」一次"))
        guard.rememberUnchanged(button, 1000L)
        assertTrue(guard.shouldSuppress(button, 2500L))
    }

    @Test
    fun anExplicitRepeatTaskAllowsTwoClicksThenSuppressesTheThird() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("连续点击「点击按钮」两次"))

        guard.noteClick(button, 1000L)
        assertFalse("the requested second click must run", guard.shouldSuppress(button, 1500L))

        guard.noteClick(button, 1200L)
        assertTrue(
            "a third click must be guarded even after verifier latency",
            guard.shouldSuppress(button, 20_000L)
        )
    }

    @Test
    fun anExplicitThreeClickTaskAllowsThreeThenSuppressesTheFourth() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("连续点击「点击按钮」3 次"))

        guard.noteClick(button, 1000L)
        assertFalse(guard.shouldSuppress(button, 1200L))
        guard.noteClick(button, 1400L)
        assertFalse(guard.shouldSuppress(button, 1600L))
        guard.noteClick(button, 1800L)
        assertTrue(guard.shouldSuppress(button, 20_000L))
    }

    @Test
    fun anExplicitRepeatTaskKeepsCountingAcrossCoordinateDrift() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("连续点击「漂移按钮」两次"))

        val first = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 400, 800)
        val second = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 620, 800)
        val third = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 840, 800)

        guard.noteClick(first, 1000L, label = "漂移按钮")
        assertFalse(
            "the requested second click must run",
            guard.shouldSuppress(second, 1200L, label = "漂移按钮")
        )
        guard.noteClick(second, 1400L, label = "漂移按钮")
        assertTrue(
            "clicking the same labeled target at a drifting point must not reset the budget",
            guard.shouldSuppress(third, 1600L, label = "漂移按钮")
        )
    }

    @Test
    fun anExplicitThreeClickTaskStopsTheFourthAfterDrift() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("连续点击「列表条目 1」3 次"))

        val first = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 400, 800)
        val second = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 410, 805)
        val third = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 700, 810)
        val fourth = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 900, 815)

        guard.noteClick(first, 1000L, label = "列表条目 1")
        assertFalse(guard.shouldSuppress(second, 1200L, label = "列表条目 1"))
        guard.noteClick(second, 1400L, label = "列表条目 1")
        assertFalse(guard.shouldSuppress(third, 1600L, label = "列表条目 1"))
        guard.noteClick(third, 1800L, label = "列表条目 1")
        assertTrue(guard.shouldSuppress(fourth, 2000L, label = "列表条目 1"))
    }
    @Test
    fun aNavigationClickDoesNotConsumeExplicitRepeatBudget() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("进入计数页后点击「点击计数」两次"))

        val navigation = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 960, 160)
        val target = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 540, 450)
        val demoPage = "demo#1#open"
        val canvasPage = "canvas#1#counter"

        guard.noteClick(navigation, 1000L, demoPage, label = "打开 Canvas 计数页")
        assertTrue("the target page is new", guard.pageChangedSinceArmed(canvasPage))
        assertFalse(
            "the navigation page must not spend the target page's clicks",
            guard.shouldSuppress(target, 1200L, canvasPage, label = "点击计数")
        )
        guard.noteClick(target, 1300L, canvasPage, label = "点击计数")
        assertFalse(
            "the requested second target click must run",
            guard.shouldSuppress(target, 1400L, canvasPage, label = "点击计数")
        )
        guard.noteClick(target, 1500L, canvasPage, label = "点击计数")
        assertTrue(
            "a third target click must be guarded",
            guard.shouldSuppress(target, 1600L, canvasPage, label = "点击计数")
        )
    }

    @Test
    fun aDifferentNamedTargetAfterTheExplicitBudgetIsAllowed() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("点击「点击计数」两次，然后点击「打开详情页」"))

        val target = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 960, 420)
        val detailButton = clickSite(top = 900, bottom = 1040)
        val page = "canvas#1#counter"

        guard.noteClick(target, 1000L, page, label = "点击计数")
        assertFalse(guard.shouldSuppress(target, 1200L, page, label = "点击计数"))
        guard.noteClick(target, 1400L, page, label = "点击计数")

        assertFalse(
            "a next-step control on the same page is not a third repeat",
            guard.shouldSuppress(detailButton, 1600L, page, label = "打开详情页")
        )
        guard.noteClick(detailButton, 1800L, page, label = "打开详情页")
        assertTrue(
            "the different control must not release the named target's budget",
            guard.shouldSuppress(target, 2000L, page, label = "点击计数")
        )
    }

    @Test
    fun aDifferentNameWinsEvenWhenTheHitRectanglesOverlap() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("点击「点击计数」两次，然后点击「打开详情页」"))

        val target = clickSite(top = 110, bottom = 210)
        val detailButton = clickSite(top = 100, bottom = 200)
        val page = "canvas#1#counter"

        guard.noteClick(target, 1000L, page, label = "点击计数")
        guard.noteClick(target, 1400L, page, label = "点击计数")
        assertFalse(
            "overlapping bounds must not turn a differently named control into a repeat",
            guard.shouldSuppress(detailButton, 1600L, page, label = "打开详情页")
        )
    }

    @Test
    fun aDifferentCoordinateTargetAfterTheExplicitBudgetIsAllowed() {
        val guard = ClickRepeatGuard()
        assertTrue(guard.resetForTask("点击「点击计数」两次，然后点击「打开详情页」"))

        val target = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 960, 420)
        val detailButton = ClickRepeatGuard.coordinateSite("com.taskwork.demotarget", 960, 900)
        val page = "canvas#1#counter"

        guard.noteClick(target, 1000L, page)
        guard.noteClick(target, 1400L, page)
        assertFalse(
            "a coordinate tap far from the repeat target is a different control",
            guard.shouldSuppress(detailButton, 1600L, page)
        )
        guard.noteClick(detailButton, 1800L, page)
        assertTrue(
            "the far coordinate tap must not extend the repeat budget",
            guard.shouldSuppress(target, 2000L, page)
        )
    }

    private fun clickSite(top: Int, bottom: Int) = ClickRepeatGuard.Site(
        packageName = "com.taskwork.demotarget",
        viewId = null,
        className = "android.widget.Button",
        left = 40,
        top = top,
        right = 1880,
        bottom = bottom
    )
    @Test
    fun aLaterSingleClickRunCanArmTheGuardAgain() {
        val guard = ClickRepeatGuard()
        guard.resetForTask("点击「点击按钮」两次")
        guard.noteClick(button, 1000L)
        assertFalse(guard.shouldSuppress(button, 1500L))
        guard.noteClick(button, 1500L)
        assertTrue(guard.shouldSuppress(button, 1800L))

        guard.resetForTask("只点击「点击按钮」一次")
        guard.rememberUnchanged(button, 3000L)
        assertTrue(guard.shouldSuppress(button, 4500L))
    }
}
