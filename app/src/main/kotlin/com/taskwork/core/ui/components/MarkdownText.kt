package com.taskwork.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.taskwork.core.ui.copyTextToClipboard
import com.taskwork.core.ui.theme.SkyBlueDeep
import com.taskwork.core.ui.theme.SkyBlueDeepLight

/** One block produced by [MarkdownParser]. */
sealed interface MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Bullet(val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val language: String?, val code: String) : MarkdownBlock
}

/**
 * A deliberately small, dependency-free Markdown parser for chat replies.
 *
 * It covers what coding agents actually emit: fenced code blocks, headings, bullets, quotes,
 * bold text and inline code. Everything else degrades to readable plain text — streaming a
 * half-written table or link must never crash the chat.
 */
object MarkdownParser {

    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^\\s*[-*+]\\s+(.*)$")
    private val quote = Regex("^\\s*>\\s?(.*)$")
    private val httpUrl = Regex("""https?://[^\s<>"'，。；：！？、]+""")
    private val sentencePunctuation = charArrayOf(
        '.', ',', ';', ':', '!', '?', '，', '。', '；', '：', '！', '？', '、'
    )

    /** Trims prose punctuation while keeping balanced parentheses that belong to the URL. */
    private fun trimUrl(value: String): String {
        var url = value
        while (url.isNotEmpty() && url.last() in sentencePunctuation) {
            url = url.dropLast(1)
        }
        val pairs = listOf(
            ')' to '(',
            ']' to '[',
            '}' to '{',
            '）' to '（',
            '】' to '【',
            '》' to '《',
            '」' to '「',
            '』' to '『',
            '”' to '“',
            '’' to '‘'
        )
        for ((closing, opening) in pairs) {
            if (url.endsWith(closing) &&
                url.count { it == closing } > url.count { it == opening }
            ) {
                url = url.dropLast(1)
            }
        }
        return url
    }

    fun parse(source: String): List<MarkdownBlock> {
        val lines = source.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var index = 0

        while (index < lines.size) {
            val line = lines[index]

            if (line.trimStart().startsWith("```")) {
                val language = line.trim().removePrefix("```").trim().takeIf { it.isNotEmpty() }
                val code = StringBuilder()
                index++
                while (index < lines.size && !lines[index].trimStart().startsWith("```")) {
                    code.append(lines[index])
                    if (index < lines.size - 1) code.append('\n')
                    index++
                }
                // Consume the closing fence when present; an unterminated fence during
                // streaming still renders whatever arrived.
                if (index < lines.size) index++
                blocks += MarkdownBlock.Code(language, code.toString().trimEnd('\n'))
                continue
            }

            if (line.isBlank()) {
                index++
                continue
            }

            val headingMatch = heading.matchEntire(line)
            if (headingMatch != null) {
                blocks += MarkdownBlock.Heading(
                    level = headingMatch.groupValues[1].length,
                    text = headingMatch.groupValues[2]
                )
                index++
                continue
            }

            val bulletMatch = bullet.matchEntire(line)
            if (bulletMatch != null) {
                blocks += MarkdownBlock.Bullet(bulletMatch.groupValues[1])
                index++
                continue
            }

            val quoteMatch = quote.matchEntire(line)
            if (quoteMatch != null) {
                blocks += MarkdownBlock.Quote(quoteMatch.groupValues[1])
                index++
                continue
            }

            val paragraph = StringBuilder(line)
            index++
            while (index < lines.size && !isBlockStart(lines[index])) {
                paragraph.append('\n').append(lines[index])
                index++
            }
            blocks += MarkdownBlock.Paragraph(paragraph.toString().trim())
        }
        return blocks
    }

    private fun isBlockStart(line: String): Boolean {
        if (line.isBlank()) return true
        if (line.trimStart().startsWith("```")) return true
        return heading.matches(line) || bullet.matches(line) || quote.matches(line)
    }

    /** Inline `**bold**` / backtick-code spans, leaving unmatched markers literal. */
    fun inline(
        text: String,
        codeBackground: Color = Color.Transparent,
        linkColor: Color = SkyBlueDeepLight
    ): AnnotatedString =
        buildAnnotatedString {
            var index = 0
            while (index < text.length) {
                val urlMatch = if (
                    text.startsWith("http://", index) ||
                    text.startsWith("https://", index)
                ) {
                    httpUrl.find(text, index)
                } else {
                    null
                }
                if (urlMatch != null && urlMatch.range.first == index) {
                    val url = trimUrl(urlMatch.value)
                    if (url.length > "https://".length) {
                        withLink(
                            LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = linkColor,
                                        textDecoration = TextDecoration.Underline
                                    )
                                )
                            )
                        ) { append(url) }
                        index += url.length
                        continue
                    }
                }
                when {
                    text.startsWith("**", index) -> {
                        val end = text.indexOf("**", index + 2)
                        if (end > index + 2) {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                append(text.substring(index + 2, end))
                            }
                            index = end + 2
                        } else {
                            append("**")
                            index += 2
                        }
                    }

                    text[index] == '`' -> {
                        val end = text.indexOf('`', index + 1)
                        if (end > index + 1) {
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    background = codeBackground
                                )
                            ) {
                                append(text.substring(index + 1, end))
                            }
                            index = end + 1
                        } else {
                            append('`')
                            index++
                        }
                    }

                    else -> {
                        append(text[index])
                        index++
                    }
                }
            }
        }
}

/**
 * Renders assistant/user message text with code blocks kept visually distinct and copyable.
 * [color] follows the bubble's foreground color, so it works on both the gradient user bubble
 * and the light assistant bubble.
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    linkColor: Color? = null
) {
    val actualLinkColor = linkColor ?: SkyBlueDeep
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    SelectionContainer {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Code -> CodeBlock(block)
                    is MarkdownBlock.Heading -> Text(
                        text = MarkdownParser.inline(block.text, linkColor = actualLinkColor),
                        color = color,
                        style = when (block.level) {
                            1 -> MaterialTheme.typography.titleMedium
                            2 -> MaterialTheme.typography.titleSmall
                            else -> MaterialTheme.typography.bodyLarge
                        }
                    )

                    is MarkdownBlock.Bullet -> Row {
                        Text("•", color = color, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            MarkdownParser.inline(block.text, linkColor = actualLinkColor),
                            color = color,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    is MarkdownBlock.Quote -> Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            MarkdownParser.inline(block.text, linkColor = actualLinkColor),
                            color = color,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    is MarkdownBlock.Paragraph -> Text(
                        text = MarkdownParser.inline(
                            block.text,
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            linkColor = actualLinkColor
                        ),
                        color = color,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(block: MarkdownBlock.Code) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1E1E24))
            .padding(start = 10.dp, top = 4.dp, end = 4.dp, bottom = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(
                text = block.language ?: "代码",
                color = Color(0xFF9E9AA8),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                    copyTextToClipboard(context, block.code, successMessage = "代码已复制")
                },
                enabled = block.code.isNotBlank(),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "复制代码",
                    tint = Color(0xFFBDB8C8),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(Modifier.size(2.dp))
        Text(
            text = block.code,
            color = Color(0xFFE8E6EA),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.horizontalScroll(rememberScrollState())
        )
    }
}
