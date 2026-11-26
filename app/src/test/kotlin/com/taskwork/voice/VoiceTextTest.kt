package com.taskwork.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextTest {

    @Test
    fun `joins Chinese tokens separated by Vosk`() {
        assertEquals(
            "打开微信找到老师发的作业",
            VoiceTextNormalizer.normalize("打开 微信 找到 老师 发的 作业")
        )
    }

    @Test
    fun `keeps spaces between Latin words`() {
        assertEquals(
            "open wechat and search homework",
            VoiceTextNormalizer.normalize("open  wechat   and search homework")
        )
    }

    @Test
    fun `keeps a single space between Chinese and Latin`() {
        assertEquals(
            "打开 WeChat 搜索",
            VoiceTextNormalizer.normalize("打开  WeChat   搜索")
        )
    }

    @Test
    fun `collapses newlines and trailing whitespace`() {
        assertEquals("你好世界", VoiceTextNormalizer.normalize("你好\n世界  "))
    }

    @Test
    fun `speak text strips markdown syntax`() {
        val spoken = SpeakText.plain(
            "## 答案\n**第一题**：选 [B](https://example.com)，因为 `2+2=4`。"
        )
        assertEquals("答案 第一题：选 B，因为 2+2=4。", spoken)
    }

    @Test
    fun `speak text drops fenced code blocks`() {
        val spoken = SpeakText.plain("结果如下：\n\n```kotlin\nval x = 1\n```\n\n完成。")
        assertFalse(spoken.contains("val x"))
        assertTrue(spoken.contains("代码略"))
        assertTrue(spoken.contains("完成"))
    }

    @Test
    fun `speak text truncates long answers on a sentence boundary`() {
        val long = "这是第一句。" + "填充内容".repeat(200)
        val spoken = SpeakText.plain(long, maxChars = 60)
        assertTrue(spoken.length <= 63)
        assertTrue(spoken.endsWith("……"))
    }

    @Test
    fun `speak text handles blank input`() {
        assertEquals("", SpeakText.plain("   "))
    }

    @Test
    fun `voice mode names round trip`() {
        VoiceInputMode.entries.forEach { mode ->
            assertEquals(mode, VoiceInputMode.fromName(mode.name))
        }
        assertEquals(VoiceInputMode.AUTO, VoiceInputMode.fromName("nonsense"))
        assertEquals(VoiceInputMode.AUTO, VoiceInputMode.fromName(null))
    }
}
