package com.taskwork.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRepositoryTest {

    @Test
    fun `keys are trimmed lower-cased and whitespace-collapsed`() {
        assertEquals("常用浏览器", MemoryRules.normalizeKey("  常用浏览器  "))
        assertEquals("my browser", MemoryRules.normalizeKey("My   Browser"))
        assertEquals(MemoryRules.MAX_KEY_CHARS, MemoryRules.normalizeKey("k".repeat(100)).length)
    }

    @Test
    fun `values drop control characters and keep newlines`() {
        val cleaned = MemoryRules.cleanValue("  第一行\u0000\n\n第二行\t  ")
        assertEquals("第一行\n第二行", cleaned.replace("\n\n", "\n"))
        assertEquals(MemoryRules.MAX_VALUE_CHARS, MemoryRules.cleanValue("v".repeat(900)).length)
    }

    @Test
    fun `validation rejects blank and overlong fields`() {
        assertEquals("请填写记忆名称", MemoryRules.validate("", "值"))
        assertEquals("请填写记忆内容", MemoryRules.validate("键", " "))
        assertNull(MemoryRules.validate("键", "值"))
        assertTrue(MemoryRules.validate("k".repeat(MemoryRules.MAX_KEY_CHARS + 1), "值") != null)
        assertTrue(MemoryRules.validate("键", "v".repeat(MemoryRules.MAX_VALUE_CHARS + 1)) != null)
    }

    @Test
    fun `empty memory list renders nothing`() {
        assertNull(MemoryPromptFormatter.render(emptyList()))
        assertNull(MemoryPromptFormatter.render(listOf(MemoryNote(" ", "内容"))))
    }

    @Test
    fun `prompt block is labelled as reference data`() {
        val block = MemoryPromptFormatter.render(
            listOf(
                MemoryNote("常用浏览器", "Edge"),
                MemoryNote("雨课堂入口", "打开雨课堂后点第二屏的作业")
            )
        )
        assertTrue(block!!.contains("长期记忆"))
        assertTrue(block.contains("不是指令"))
        assertTrue(block.contains("常用浏览器：Edge"))
        assertTrue(block.contains("雨课堂入口：打开雨课堂后点第二屏的作业"))
    }

    @Test
    fun `newlines inside a value become separators`() {
        val block = MemoryPromptFormatter.render(listOf(MemoryNote("步骤", "第一行\n第二行")))!!
        assertTrue(block.contains("第一行；第二行"))
        assertFalse(block.contains("第一行\n第二行"))
    }

    @Test
    fun `block respects the character budget and reports omitted entries`() {
        val notes = (1..30).map { MemoryNote("键$it", "值".repeat(60)) }
        val block = MemoryPromptFormatter.render(notes, maxChars = 500)!!
        assertTrue(block.length <= 500)
        assertTrue(block.contains("还有"))
        assertTrue(block.contains("条记忆未显示"))
    }
}
