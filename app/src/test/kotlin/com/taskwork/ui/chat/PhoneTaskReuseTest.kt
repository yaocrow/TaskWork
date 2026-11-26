package com.taskwork.ui.chat

import com.taskwork.data.prompts.PromptTemplateRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTaskReuseTest {

    @Test
    fun keepsTheFullInstructionAsThePrompt() {
        val task = "手机任务：打开设置，进入 Wi-Fi 页面，读出当前网络名称"
        assertEquals(task, PhoneTaskReuse.templatePrompt(task))
    }

    @Test
    fun titleDropsTheTaskPrefixAndLaterClauses() {
        assertEquals(
            "打开设置",
            PhoneTaskReuse.templateTitle(
                "手机任务：打开设置，进入 Wi-Fi 页面，读出当前网络名称",
                emptyList()
            )
        )
    }

    @Test
    fun titleAcceptsAnEnglishColonAndCollapsesWhitespace() {
        assertEquals(
            "打开设置",
            PhoneTaskReuse.templateTitle("  手机任务:  打开设置 。进入 Wi-Fi 页面", emptyList())
        )
    }

    @Test
    fun duplicateTitleGetsASuffixOnTheFirstClause() {
        assertEquals(
            "打开设置（2）",
            PhoneTaskReuse.templateTitle("手机任务：打开设置，进入 Wi-Fi 页面", listOf("打开设置"))
        )
    }

    @Test
    fun duplicateTitleFindsTheNextFreeSuffix() {
        assertEquals(
            "打开设置（3）",
            PhoneTaskReuse.templateTitle(
                "手机任务：打开设置，进入 Wi-Fi 页面",
                listOf("打开设置", "打开设置（2）")
            )
        )
    }

    @Test
    fun longTitleStaysWithinTheTemplateLimitEvenWithASuffix() {
        val firstClause = "打开设置并依次检查网络连接状态与已保存的无线网络列表以及代理配置"
        val first = PhoneTaskReuse.templateTitle("手机任务：$firstClause", emptyList())
        val second = PhoneTaskReuse.templateTitle("手机任务：$firstClause", listOf(first))

        assertTrue(first.length <= PromptTemplateRules.MAX_TITLE_CHARS)
        assertTrue(second.length <= PromptTemplateRules.MAX_TITLE_CHARS)
        assertTrue(second.endsWith("（2）"))
    }

    @Test
    fun blankTaskFallsBackToAReadableTitle() {
        assertEquals("手机任务", PhoneTaskReuse.templateTitle("手机任务：   ", emptyList()))
    }
}