package com.taskwork.phone.actuator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNameMatcherTest {

    private val apps = mapOf(
        "com.tencent.mm" to "微信",
        "com.tencent.weread" to "微信读书",
        "com.example.wechatwork" to "企业微信"
    )

    @Test
    fun exactLabelWinsOverAppsThatContainIt() {
        val result = AppNameMatcher.resolve("微信", apps)
        assertTrue(result is AppNameMatcher.Result.Match)
        assertEquals("com.tencent.mm", (result as AppNameMatcher.Result.Match).packageName)
    }

    @Test
    fun packageNameMatchesExactly() {
        val result = AppNameMatcher.resolve("com.tencent.weread", apps)
        assertTrue(result is AppNameMatcher.Result.Match)
        assertEquals("微信读书", (result as AppNameMatcher.Result.Match).label)
    }

    @Test
    fun substringMatchingMultipleAppsIsAmbiguous() {
        val result = AppNameMatcher.resolve("tencent", apps)
        // Two packages contain "tencent", so a substring query is genuinely ambiguous.
        assertTrue(result is AppNameMatcher.Result.Ambiguous)
    }

    @Test
    fun unknownNameIsNotFound() {
        assertEquals(
            AppNameMatcher.Result.NotFound,
            AppNameMatcher.resolve("不存在的应用", apps)
        )
    }

    @Test
    fun labelWithExtraSpacesStillMatchesExactly() {
        val spaced = mapOf("com.taskwork.demotarget" to "TaskWork 操控测试目标")
        val result = AppNameMatcher.resolve("TaskWork操控测试目标", spaced)
        assertTrue(result is AppNameMatcher.Result.Match)
        assertEquals(
            "com.taskwork.demotarget",
            (result as AppNameMatcher.Result.Match).packageName
        )
    }

    @Test
    fun labelPrefixWithDescriptorMatchesWhenUnique() {
        val demo = mapOf("com.taskwork.demotarget" to "TaskWork Demo Target")
        val result = AppNameMatcher.resolve("TaskWork操控测试目标", demo)
        assertTrue(result is AppNameMatcher.Result.Match)
        assertEquals(
            "com.taskwork.demotarget",
            (result as AppNameMatcher.Result.Match).packageName
        )
    }

    @Test
    fun multipleLabelPrefixCandidatesStayAmbiguous() {
        val appsWithPrefix = mapOf(
            "com.example.work" to "TaskWork",
            "com.example.work.demo" to "TaskWork Demo Target"
        )
        val result = AppNameMatcher.resolve("TaskWork操控测试目标", appsWithPrefix)
        assertTrue(result is AppNameMatcher.Result.Ambiguous)
    }

    @Test
    fun shortSystemLabelMatchesCommonChineseAlias() {
        val systemApps = mapOf(
            "com.android.documentsui" to "文件",
            "com.android.settings" to "设置"
        )
        val files = AppNameMatcher.resolve("文件管理", systemApps)
        assertTrue(files is AppNameMatcher.Result.Match)
        assertEquals("com.android.documentsui", (files as AppNameMatcher.Result.Match).packageName)

        val settings = AppNameMatcher.resolve("系统设置", systemApps)
        assertTrue(settings is AppNameMatcher.Result.Match)
        assertEquals("com.android.settings", (settings as AppNameMatcher.Result.Match).packageName)
    }

    @Test
    fun exactRealLabelStillWinsOverAlias() {
        val systemApps = mapOf(
            "com.android.documentsui" to "文件",
            "com.example.filemanager" to "文件管理"
        )
        val result = AppNameMatcher.resolve("文件管理", systemApps)
        assertTrue(result is AppNameMatcher.Result.Match)
        assertEquals("com.example.filemanager", (result as AppNameMatcher.Result.Match).packageName)
    }
}
