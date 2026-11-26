package com.taskwork.core.ui.components

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesFencedCodeBlockAndLanguage() {
        val blocks = MarkdownParser.parse(
            "先看代码：\n```kotlin\nval a = 1\nprintln(a)\n```\n结束"
        )
        assertEquals(3, blocks.size)
        val code = blocks[1] as MarkdownBlock.Code
        assertEquals("kotlin", code.language)
        assertEquals("val a = 1\nprintln(a)", code.code)
        assertEquals("结束", (blocks[2] as MarkdownBlock.Paragraph).text)
    }

    @Test
    fun parsesHeadingBulletAndQuote() {
        val blocks = MarkdownParser.parse("# 标题\n- 第一项\n- 第二项\n> 引用")
        assertEquals(MarkdownBlock.Heading(1, "标题"), blocks[0])
        assertEquals(MarkdownBlock.Bullet("第一项"), blocks[1])
        assertEquals(MarkdownBlock.Bullet("第二项"), blocks[2])
        assertEquals(MarkdownBlock.Quote("引用"), blocks[3])
    }

    @Test
    fun keepsParagraphLineBreaks() {
        val blocks = MarkdownParser.parse("第一行\n第二行\n\n下一段")
        assertEquals("第一行\n第二行", (blocks[0] as MarkdownBlock.Paragraph).text)
        assertEquals("下一段", (blocks[1] as MarkdownBlock.Paragraph).text)
    }

    @Test
    fun unterminatedFenceStillRendersDuringStreaming() {
        val blocks = MarkdownParser.parse("```python\nprint(1)")
        val code = blocks.single() as MarkdownBlock.Code
        assertEquals("python", code.language)
        assertEquals("print(1)", code.code)
    }

    @Test
    fun inlineFormattingProducesBoldAndMonospaceSpans() {
        val text = MarkdownParser.inline("你好 **世界** 和 `code`")
        assertEquals("你好 世界 和 code", text.text)
        assertTrue(text.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(text.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun unmatchedMarkersStayLiteral() {
        val text = MarkdownParser.inline("**未闭合 and `code")
        assertEquals("**未闭合 and `code", text.text)
    }

    @Test
    fun httpUrlsBecomeClickableAndDropSentencePunctuation() {
        val text = MarkdownParser.inline(
            "打开 https://example.com/docs?q=1，然后看 https://example.org/a_(b)."
        )
        assertEquals(
            "打开 https://example.com/docs?q=1，然后看 https://example.org/a_(b).",
            text.text
        )
        val links = text.getLinkAnnotations(0, text.length).map { it.item as LinkAnnotation.Url }
        assertEquals(
            listOf("https://example.com/docs?q=1", "https://example.org/a_(b)"),
            links.map { it.url }
        )
    }

    @Test
    fun bareDomainStaysPlainText() {
        val text = MarkdownParser.inline("看 example.com 就够了")
        assertEquals("看 example.com 就够了", text.text)
        assertTrue(text.getLinkAnnotations(0, text.length).isEmpty())
    }

    @Test
    fun fullWidthClosingBracketStaysOutsideTheLink() {
        val text = MarkdownParser.inline("看（https://example.org/c）")
        val link = text.getLinkAnnotations(0, text.length).single().item as LinkAnnotation.Url
        assertEquals("https://example.org/c", link.url)
    }
}
