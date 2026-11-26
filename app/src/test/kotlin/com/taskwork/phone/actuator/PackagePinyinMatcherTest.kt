package com.taskwork.phone.actuator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PackagePinyinMatcherTest {

    @Test
    fun `matches a brand to its pinyin package segment`() {
        val apps = linkedMapOf(
            "com.xuetangx.ykt" to "雨课堂",
            "com.baidu.tieba" to "百度贴吧",
            "com.taskwork" to "TaskWork"
        )

        assertEquals(
            "com.xuetangx.ykt",
            PackagePinyinMatcher.find("xuetangzaixian", apps)
        )
    }

    @Test
    fun `does not match a different pinyin`() {
        val apps = linkedMapOf("com.xuetangx.ykt" to "雨课堂")

        assertNull(PackagePinyinMatcher.find("yuketang", apps))
    }

    @Test
    fun `rejects an ambiguous best prefix`() {
        val apps = linkedMapOf(
            "com.xueba.reader" to "学宝",
            "com.xueba.search" to "学霸"
        )

        assertNull(PackagePinyinMatcher.find("xuebaoziliao", apps))
    }

    @Test
    fun `ignores short package components`() {
        val apps = linkedMapOf("com.ai.xue" to "学")

        assertNull(PackagePinyinMatcher.find("xuetang", apps))
    }
}
