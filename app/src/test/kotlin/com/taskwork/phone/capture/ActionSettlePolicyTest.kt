package com.taskwork.phone.capture

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionSettlePolicyTest {

    private suspend fun elapsedFor(policy: StabilityPolicy): Long {
        var now = 1_000L
        val start = now
        StabilityAwaiter.awaitStable(
            policy = policy,
            now = { now },
            lastEventAt = { 1_000L },
            eventVersion = { 0L },
            pause = { ms -> now += ms }
        )
        return now - start
    }

    @Test
    fun clickWaitsShorterThanTheOldEightHundredMillisecondCeiling() = runTest {
        val elapsed = elapsedFor(ActionSettlePolicy.click)
        assertTrue("click settle was $elapsed ms", elapsed <= 120L)
        assertTrue(ActionSettlePolicy.click.maxWaitMs <= 420L)
    }

    @Test
    fun inputAndScrollReturnFasterThanClick() = runTest {
        val input = elapsedFor(ActionSettlePolicy.input)
        val scroll = elapsedFor(ActionSettlePolicy.scroll)
        assertTrue("input settle was $input ms", input <= 90L)
        assertTrue("scroll settle was $scroll ms", scroll <= 85L)
    }

    @Test
    fun windowSwitchingActionsKeepTheGenerousCeiling() {
        assertEquals(ActionSettlePolicy.page, ActionSettlePolicy.forAction("打开应用"))
        assertEquals(ActionSettlePolicy.page, ActionSettlePolicy.forAction("返回"))
        assertEquals(ActionSettlePolicy.page, ActionSettlePolicy.forAction("回车/搜索"))
    }

    @Test
    fun actionLabelsMapToTheirOwnBudgets() {
        assertEquals(ActionSettlePolicy.click, ActionSettlePolicy.forAction("点击"))
        assertEquals(ActionSettlePolicy.click, ActionSettlePolicy.forAction("坐标点击"))
        assertEquals(ActionSettlePolicy.input, ActionSettlePolicy.forAction("输入文本"))
        assertEquals(ActionSettlePolicy.input, ActionSettlePolicy.forAction("坐标输入"))
        assertEquals(ActionSettlePolicy.scroll, ActionSettlePolicy.forAction("滚动"))
        assertEquals(ActionSettlePolicy.scroll, ActionSettlePolicy.forAction("滑动"))
    }

    @Test
    fun clickContentProbeIsCappedAtThreeHundredMilliseconds() {
        assertEquals(300L, ActionSettlePolicy.clickContent.maxWaitMs)
        assertTrue(ActionSettlePolicy.clickContent.pollIntervalMs < ActionSettlePolicy.clickContent.maxWaitMs)
    }
}