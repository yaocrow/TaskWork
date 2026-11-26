package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalMacroExtractorTest {

    @Test
    fun extractsChineseOpenAppFromALeadingCommand() {
        assertEquals("设置", LocalMacroExtractor.explicitOpenApp("打开设置并搜索 W"))
        assertEquals("微信", LocalMacroExtractor.explicitOpenApp("请帮我打开微信，然后发消息"))
        assertEquals("设置", LocalMacroExtractor.explicitOpenApp("打开设置里的深色主题"))
        assertEquals(
            "设置",
            LocalMacroExtractor.explicitOpenApp("在这台手机上打开名为「设置」的应用")
        )
    }

    @Test
    fun stripsDeviceLocationBeforeAnAppName() {
        assertEquals(
            "TaskWork Demo Target",
            LocalMacroExtractor.explicitOpenApp(
                "打开手机上的 TaskWork Demo Target 应用，找到并点击「点击按钮」，使页面上的计数增加"
            )
        )
    }

    @Test
    fun rejectsNonAppOpenPhrases() {
        assertNull(LocalMacroExtractor.explicitOpenApp("打开思路"))
        assertNull(LocalMacroExtractor.explicitOpenApp("帮我看看这个页面"))
    }

    @Test
    fun extractsEnglishOpenApp() {
        assertEquals(
            "Settings",
            LocalMacroExtractor.explicitOpenAppEnglish("Open Settings and search for W")
        )
        assertEquals(
            "Calculator",
            LocalMacroExtractor.explicitOpenAppEnglish("Launch Calculator")
        )
    }

    @Test
    fun extractsScrollTarget() {
        assertEquals("电池", LocalMacroExtractor.explicitScrollTarget("滚动找到电池"))
        assertEquals(
            "省电模式",
            LocalMacroExtractor.explicitScrollTarget("在设置里向下滚动找到「省电模式」")
        )
        assertEquals(
            "Battery",
            LocalMacroExtractor.explicitScrollTarget("Open Settings then scroll to Battery")
        )
    }

    @Test
    fun extractsMultiWordEnglishLabelInsideAChineseCommand() {
        assertEquals(
            "TaskWork Demo Target",
            LocalMacroExtractor.explicitOpenApp(
                "帮我打开 TaskWork Demo Target 然后滚动找到 列表条目 20"
            )
        )
        assertEquals(
            "列表条目 20",
            LocalMacroExtractor.explicitScrollTarget(
                "帮我打开 TaskWork Demo Target 然后滚动找到 列表条目 20"
            )
        )
    }

    @Test
    fun recognisesOnlyCompleteOpenAndScrollRecipes() {
        org.junit.Assert.assertTrue(
            LocalMacroExtractor.isOpenAndScrollOnlyRequest(
                "帮我打开 TaskWork Demo Target 然后滚动找到 列表条目 20"
            )
        )
        org.junit.Assert.assertFalse(
            LocalMacroExtractor.isOpenAndScrollOnlyRequest(
                "帮我打开 TaskWork Demo Target 然后滚动找到 列表条目 20 并点击"
            )
        )
        org.junit.Assert.assertFalse(
            LocalMacroExtractor.isOpenAndScrollOnlyRequest("打开设置")
        )
    }

    @Test
    fun rejectsScrollWithoutTextTarget() {
        assertNull(LocalMacroExtractor.explicitScrollTarget("滚动到页面底部"))
        assertNull(LocalMacroExtractor.explicitScrollTarget("向下滑动"))
    }
}
