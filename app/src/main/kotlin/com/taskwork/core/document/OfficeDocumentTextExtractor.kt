package com.taskwork.core.document

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Text pulled out of an Office Open XML document, plus enough metadata for the notice. */
data class OfficeExtraction(
    val text: String,
    val partCount: Int,
    val label: String
)

/**
 * Local, dependency-free text extraction for the zip-based Microsoft Office formats.
 *
 * This deliberately does not use Apache POI: POI pulls in java.awt and a large dependency graph
 * that is brittle on Android. DOCX/PPTX/XLSX are just zip archives with XML parts, and the
 * app only needs the visible text for the model.
 */
object OfficeDocumentTextExtractor {

    private const val MAX_ENTRIES = 240
    private const val MAX_ENTRY_BYTES = 24 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 64 * 1024 * 1024

    private val slideName = Regex("""ppt/slides/slide(\d+)\.xml""")
    private val sheetName = Regex("""xl/worksheets/sheet(\d+)\.xml""")

    fun extract(extension: String, bytes: ByteArray): OfficeExtraction? = when (extension.lowercase()) {
        "docx" -> extractWord(bytes)
        "pptx" -> extractPowerPoint(bytes)
        "xlsx" -> extractExcel(bytes)
        "odt", "ods", "odp" -> extractOpenDocument(extension.lowercase(), bytes)
        else -> null
    }

    private fun extractWord(bytes: ByteArray): OfficeExtraction {
        val entries = readEntries(bytes)
        val main = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Word 文档缺少正文（word/document.xml）")
        val out = StringBuilder()
        walkText(parseXml(main).documentElement, out)
        // Headers and footers often carry page numbers only, but footnotes can contain
        // substantive content. Keep them clearly separated so the model can tell them apart.
        for ((name, data) in entries.filterKeys {
            it == "word/footnotes.xml" || it == "word/endnotes.xml"
        }.toSortedMap()) {
            val text = extractPlainText(parseXml(data))
            if (text.isNotBlank()) {
                out.append("\n\n[${if (name.contains("footnote")) "脚注" else "尾注"}]\n")
                out.append(text)
            }
        }
        return OfficeExtraction(clean(out), 1, "Word 文档")
    }

    private fun extractPowerPoint(bytes: ByteArray): OfficeExtraction {
        val entries = readEntries(bytes)
        val slides = entries.entries
            .mapNotNull { (name, data) -> slideName.matchEntire(name)?.let { it.groupValues[1].toInt() to data } }
            .sortedBy { it.first }
        if (slides.isEmpty()) throw IllegalArgumentException("PowerPoint 文档中没有找到幻灯片")

        val out = StringBuilder()
        for ((number, data) in slides) {
            val text = extractPlainText(parseXml(data))
            out.append("\n\n[第 $number 页]\n")
            if (text.isBlank()) out.append("（本页没有可提取文字）") else out.append(text)
        }
        return OfficeExtraction(clean(out), slides.size, "PowerPoint · ${slides.size} 页")
    }

    private fun extractExcel(bytes: ByteArray): OfficeExtraction {
        val entries = readEntries(bytes)
        val shared = entries["xl/sharedStrings.xml"]?.let(::readSharedStrings).orEmpty()
        val sheets = entries.entries
            .mapNotNull { (name, data) -> sheetName.matchEntire(name)?.let { it.groupValues[1].toInt() to data } }
            .sortedBy { it.first }
        if (sheets.isEmpty()) throw IllegalArgumentException("Excel 工作簿中没有找到工作表")

        val names = readSheetNames(entries["xl/workbook.xml"])
        val out = StringBuilder()
        for ((index, data) in sheets) {
            val sheetNameLabel = names.getOrNull(index - 1) ?: "工作表 $index"
            out.append("\n\n[工作表：$sheetNameLabel]\n")
            out.append(readSheet(parseXml(data), shared))
        }
        return OfficeExtraction(clean(out), sheets.size, "Excel · ${sheets.size} 个工作表")
    }

    private fun extractOpenDocument(extension: String, bytes: ByteArray): OfficeExtraction {
        val entries = readEntries(bytes)
        val content = entries["content.xml"]
            ?: throw IllegalArgumentException("OpenDocument 文件缺少正文（content.xml）")
        val out = StringBuilder()
        walkCharacterText(parseXml(content).documentElement, out)
        val label = when (extension) {
            "odt" -> "OpenDocument 文本文档"
            "ods" -> "OpenDocument 表格"
            else -> "OpenDocument 演示文稿"
        }
        return OfficeExtraction(clean(out), 1, label)
    }

    // ---- zip ------------------------------------------------------------------------------

    private fun readEntries(bytes: ByteArray): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                try {
                    if (entry.isDirectory) continue
                    if (result.size >= MAX_ENTRIES) break
                    if (!isWantedEntry(entry.name)) continue
                    val data = readEntry(zip, MAX_ENTRY_BYTES)
                    total += data.size
                    if (total > MAX_TOTAL_BYTES) {
                        throw IllegalArgumentException("文档解压后过大，无法在手机上安全解析")
                    }
                    result[entry.name] = data
                } finally {
                    runCatching { zip.closeEntry() }
                }
            }
        }
        return result
    }

    private fun isWantedEntry(name: String): Boolean =
        name == "word/document.xml" ||
            name == "word/footnotes.xml" ||
            name == "word/endnotes.xml" ||
            name == "xl/sharedStrings.xml" ||
            name == "xl/workbook.xml" ||
            name == "content.xml" ||
            slideName.matches(name) ||
            sheetName.matches(name)

    private fun readEntry(zip: ZipInputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = zip.read(buffer)
            if (read <= 0) break
            total += read
            if (total > limit) throw IllegalArgumentException("文档中的单个部件过大")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    // ---- XML ------------------------------------------------------------------------------

    private fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // Document files are untrusted input. Do not resolve external entities or DTDs; a
        // malicious attachment must not be able to read local files or make network requests.
        runCatching {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        }
        runCatching {
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        runCatching {
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        runCatching { factory.isXIncludeAware = false }
        runCatching { factory.isExpandEntityReferences = false }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun localName(node: Node): String =
        node.localName ?: node.nodeName.substringAfter(':')

    /** Preserve paragraphs and table cells instead of flattening the whole document. */
    private fun walkText(node: Node, out: StringBuilder) {
        if (node.nodeType == Node.ELEMENT_NODE) {
            val name = localName(node)
            when (name) {
                "t" -> out.append(node.textContent.orEmpty())
                "tab" -> out.append('\t')
                "br" -> out.append('\n')
            }
            for (index in 0 until node.childNodes.length) {
                walkText(node.childNodes.item(index), out)
            }
            when (name) {
                "p" -> out.append('\n')
                "tr" -> out.append('\n')
                "tc" -> out.append('\t')
            }
        }
    }

    private fun extractPlainText(doc: Document): String {
        val out = StringBuilder()
        walkText(doc.documentElement, out)
        return clean(out)
    }

    /**
     * OpenDocument stores ordinary paragraph text as character data directly under
     * text:p / text:h, unlike OOXML which uses a separate run element. This walker keeps
     * those character nodes while still mapping paragraphs, table cells and line breaks.
     */
    private fun walkCharacterText(node: Node, out: StringBuilder) {
        if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
            val value = node.nodeValue.orEmpty()
            if (value.isNotBlank()) out.append(value)
            return
        }
        if (node.nodeType != Node.ELEMENT_NODE) return
        val name = localName(node)
        when (name) {
            "tab" -> out.append('\t')
            "line-break" -> out.append('\n')
        }
        for (index in 0 until node.childNodes.length) {
            walkCharacterText(node.childNodes.item(index), out)
        }
        when (name) {
            "p", "h", "table-row" -> out.append('\n')
            "table-cell" -> out.append('\t')
        }
    }

    private fun readSharedStrings(bytes: ByteArray): List<String> {
        val doc = parseXml(bytes)
        val nodes = doc.getElementsByTagNameNS("*", "si")
        return (0 until nodes.length).map { index ->
            val element = nodes.item(index) as? Element ?: return@map ""
            val text = StringBuilder()
            val runs = element.getElementsByTagNameNS("*", "t")
            for (run in 0 until runs.length) {
                text.append(runs.item(run)?.textContent.orEmpty())
            }
            text.toString()
        }
    }

    private fun readSheetNames(bytes: ByteArray?): List<String> {
        if (bytes == null) return emptyList()
        val doc = runCatching { parseXml(bytes) }.getOrNull() ?: return emptyList()
        val sheets = doc.getElementsByTagNameNS("*", "sheet")
        return (0 until sheets.length).mapNotNull { index ->
            (sheets.item(index) as? Element)?.getAttribute("name")?.ifBlank { null }
        }
    }

    private fun readSheet(doc: Document, shared: List<String>): String {
        val rows = doc.getElementsByTagNameNS("*", "row")
        val out = StringBuilder()
        for (rowIndex in 0 until rows.length) {
            val row = rows.item(rowIndex) as? Element ?: continue
            val cells = row.getElementsByTagNameNS("*", "c")
            val rowText = StringBuilder()
            for (cellIndex in 0 until cells.length) {
                val cell = cells.item(cellIndex) as? Element ?: continue
                val ref = cell.getAttribute("r").ifBlank { "${cellIndex + 1}" }
                val value = cellValue(cell, shared)
                if (value.isNotBlank()) {
                    if (rowText.isNotEmpty()) rowText.append(" | ")
                    rowText.append(ref).append(": ").append(value)
                }
            }
            if (rowText.isNotEmpty()) {
                out.append("第 ${rowIndex + 1} 行: ").append(rowText).append('\n')
            }
        }
        return out.toString()
    }

    private fun cellValue(cell: Element, shared: List<String>): String {
        val type = cell.getAttribute("t")
        val valueNode = firstChild(cell, "v")
        val raw = valueNode?.textContent.orEmpty()
        return when (type) {
            "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) } ?: raw
            "inlineStr" -> inlineText(cell)
            "b" -> if (raw == "1") "TRUE" else if (raw == "0") "FALSE" else raw
            "str", "e" -> raw
            else -> raw.ifBlank { inlineText(cell) }
        }
    }

    private fun inlineText(cell: Element): String {
        val child = firstChild(cell, "is") ?: return ""
        val text = StringBuilder()
        val runs = child.getElementsByTagNameNS("*", "t")
        for (i in 0 until runs.length) text.append(runs.item(i)?.textContent.orEmpty())
        return text.toString()
    }

    private fun firstChild(element: Element, name: String): Element? {
        val children = element.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && localName(node) == name) {
                return node as? Element
            }
        }
        return null
    }

    private fun clean(text: CharSequence): String = text
        .toString()
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace('\u0000', ' ')
        .replace(Regex("[ \t]+\n"), "\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}
