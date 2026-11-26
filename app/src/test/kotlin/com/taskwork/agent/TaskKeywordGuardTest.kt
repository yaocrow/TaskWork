package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskKeywordGuardTest {

    @Test
    fun extractsChineseKeywordAfterSearch() {
        assertEquals("孙笑川吧", TaskKeywordGuard.extractKeyword("打开百度贴吧搜索孙笑川吧"))
        assertEquals("孙笑川吧", TaskKeywordGuard.extractKeyword("帮我打开百度贴吧搜索孙笑川吧并找到麦穗与羊的帖子"))
    }

    @Test
    fun quotedKeywordWins() {
        assertEquals("麦穗与羊", TaskKeywordGuard.extractKeyword("在贴吧搜索「麦穗与羊」并进入"))
    }

    @Test
    fun extractsEnglishKeyword() {
        assertEquals(
            "Sun Xiaochuan bar",
            TaskKeywordGuard.extractKeyword("Open Baidu Tieba and search Sun Xiaochuan bar")
        )
    }

    @Test
    fun extractsQuotedInputLiteral() {
        assertEquals(
            "TaskWork",
            TaskKeywordGuard.extractInputLiteral(
                "打开TaskWork操控测试目标，在普通文本输入框输入“TaskWork”，然后滚动"
            )
        )
    }

    @Test
    fun extractsBareAsciiInputLiteral() {
        assertEquals(
            "TaskWork",
            TaskKeywordGuard.extractInputLiteral("点击按钮，输入TaskWork，然后滚动")
        )
    }

    @Test
    fun forcesTheExplicitLiteralOverAnAppName() {
        val action = AgentAction.InputText(null, 7, "TaskWork操控测试目标")
        val guarded = TaskKeywordGuard.applyInputLiteral(action, "TaskWork")
        assertEquals("TaskWork", (guarded as AgentAction.InputText).text)
    }

    @Test
    fun doesNotTouchNonInputActions() {
        val action = AgentAction.TapText(null, "TaskWork")
        assertTrue(TaskKeywordGuard.applyInputLiteral(action, "TaskWork") === action)
    }

    @Test
    fun returnsNullWhenThereIsNoSearchPhrase() {
        assertNull(TaskKeywordGuard.extractKeyword("打开设置"))
        assertNull(TaskKeywordGuard.extractKeyword(""))
    }

    @Test
    fun restoresOneLookalikeCharacter() {
        val action = AgentAction.InputText(null, 7, "孙小川吧")
        val guarded = TaskKeywordGuard.apply(action, "孙笑川吧")
        assertEquals("孙笑川吧", (guarded as AgentAction.InputText).text)
    }

    @Test
    fun restoresDroppedSuffix() {
        val action = AgentAction.InputTextAt(null, 100, 200, "南宁东")
        val guarded = TaskKeywordGuard.apply(action, "南宁东站")
        assertEquals("南宁东站", (guarded as AgentAction.InputTextAt).text)
    }

    @Test
    fun leavesUnrelatedTextAlone() {
        val action = AgentAction.InputText(null, 7, "19")
        val guarded = TaskKeywordGuard.apply(action, "孙笑川吧")
        assertTrue(guarded === action)
    }

    @Test
    fun leavesCompletelyDifferentKeywordAlone() {
        val action = AgentAction.InputTextAt(null, 100, 200, "北京西站")
        val guarded = TaskKeywordGuard.apply(action, "南宁东站")
        assertTrue(guarded === action)
    }
}
