package com.taskwork.core.artifact

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * One proposed artifact extracted from a chat message. The factory is intentionally pure:
 * the same text always yields the same suffix and name, which makes the save action
 * predictable and gives JVM tests a meaningful seam.
 */
data class ArtifactDraft(
    val baseName: String,
    val extension: String,
    val mimeType: String,
    val kind: ArtifactKind,
    val content: String
)

object ArtifactDraftFactory {

    private val fencePattern = Regex(
        "(```|~~~)([A-Za-z0-9_+.#-]*)[ \\t]*\\r?\\n([\\s\\S]*?)\\r?\\n\\1"
    )
    private val headingPattern = Regex("^(#{1,6})\\s+(.+)$")
    private val tableSeparator = Regex(":?-{3,}:?")

    /**
     * Picks the most useful representation:
     * 1. a single fenced code block becomes a source file;
     * 2. a Markdown table becomes CSV;
     * 3. a whole JSON object/array becomes .json;
     * 4. a whole HTML document becomes .html;
     * 5. everything else becomes a Markdown report.
     *
     * If a message contains one code block plus a long explanation, it stays a Markdown
     * report so the surrounding reasoning is not discarded.
     */
    fun fromMessage(content: String, role: String = ""): ArtifactDraft {
        val cleaned = content.trim()
        val roleFallback = when (role.lowercase()) {
            "assistant" -> "AI 产物"
            "user" -> "我的文本"
            else -> "任务产物"
        }

        val fences = fencePattern.findAll(cleaned).toList()
        if (fences.size == 1) {
            val fence = fences.first()
            val beforeAndAfter = cleaned.removeRange(fence.range).trim()
            val code = fence.groupValues[3].trimEnd()
            if (code.isNotBlank() && beforeAndAfter.length <= 240) {
                val language = fence.groupValues[2]
                val extension = ArtifactFormats.extensionForLanguage(language) ?: "txt"
                val title = titleFrom(beforeAndAfter).ifBlank {
                    if (language.isBlank()) "代码片段" else "${language} 代码"
                }
                return draft(title, extension, code)
            }
        }

        extractTable(cleaned)?.let { table ->
            val title = titleFrom(table.titlePrefix).ifBlank { "表格" }
            return draft(title, "csv", table.toCsv())
        }

        if (looksLikeJson(cleaned)) {
            return draft("JSON 数据", "json", cleaned)
        }

        if (looksLikeHtml(cleaned)) {
            return draft(titleFrom(cleaned).ifBlank { "HTML 页面" }, "html", cleaned)
        }

        return draft(titleFrom(cleaned).ifBlank { roleFallback }, "md", cleaned)
    }

    private fun draft(baseName: String, extension: String, content: String): ArtifactDraft =
        ArtifactDraft(
            baseName = baseName,
            extension = extension,
            mimeType = ArtifactFormats.mimeFor(extension),
            kind = ArtifactFormats.kindFor(extension),
            content = content
        )

    private fun titleFrom(text: String): String {
        val lines = text.lines()
        val heading = lines.firstOrNull { headingPattern.matches(it.trim()) }
            ?.let { headingPattern.matchEntire(it.trim())?.groupValues?.get(2) }
        if (!heading.isNullOrBlank()) return cleanTitle(heading)

        val first = lines.asSequence()
            .map { it.trim() }
            .firstOrNull {
                it.isNotBlank() &&
                    !it.startsWith("```") &&
                    !it.startsWith("~~~") &&
                    !it.startsWith("{") &&
                    !it.startsWith("[") &&
                    !it.startsWith("<") &&
                    it != "---"
            }
            ?: return ""
        return cleanTitle(first)
    }

    private fun cleanTitle(raw: String): String = raw
        .replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("[*_`>#]"), "")
        .replace(Regex("^[\\-+\\s]+"), "")
        .trim()
        .take(48)

    private fun looksLikeJson(text: String): Boolean {
        if (!text.startsWith("{") && !text.startsWith("[")) return false
        return runCatching { Json.parseToJsonElement(text) }
            .getOrNull()
            .let { it is JsonObject || it is JsonArray }
    }

    private fun looksLikeHtml(text: String): Boolean =
        text.startsWith("<!DOCTYPE html", ignoreCase = true) ||
            text.startsWith("<html", ignoreCase = true)

    private data class Table(val titlePrefix: String, val rows: List<List<String>>) {
        fun toCsv(): String = rows.joinToString("\n") { row ->
            row.joinToString(",") { cell ->
                if (cell.contains(',') || cell.contains('"') || cell.contains('\n')) {
                    "\"${cell.replace("\"", "\"\"")}\""
                } else {
                    cell
                }
            }
        }
    }

    private fun extractTable(text: String): Table? {
        val lines = text.lines()
        var best: Table? = null
        var index = 0
        while (index < lines.size - 1) {
            val header = parseRow(lines[index])
            val separator = parseRow(lines[index + 1])
            if (header.size >= 2 && separator.size == header.size && isSeparator(separator)) {
                val rows = mutableListOf(header)
                var cursor = index + 2
                while (cursor < lines.size) {
                    val row = parseRow(lines[cursor])
                    if (row.size < 2) break
                    rows += row
                    cursor++
                }
                if (rows.size >= 2 && (best == null || rows.size > best.rows.size)) {
                    best = Table(
                        titlePrefix = lines.take(index).joinToString("\n"),
                        rows = rows
                    )
                }
                index = cursor
            } else {
                index++
            }
        }
        return best
    }

    private fun parseRow(line: String): List<String> {
        val trimmed = line.trim()
        if (!trimmed.startsWith("|") && !trimmed.endsWith("|")) return emptyList()
        val raw = trimmed.removePrefix("|").removeSuffix("|")
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in raw) {
            when {
                escaped -> {
                    if (ch == '|') current.append('|') else {
                        current.append('\\')
                        current.append(ch)
                    }
                    escaped = false
                }
                ch == '\\' -> escaped = true
                ch == '|' -> {
                    cells += current.toString().trim()
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        cells += current.toString().trim()
        return cells
    }

    private fun isSeparator(cells: List<String>): Boolean =
        cells.all { tableSeparator.matches(it.replace(" ", "")) }
}
