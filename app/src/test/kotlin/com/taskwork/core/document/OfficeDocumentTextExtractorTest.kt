package com.taskwork.core.document

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeDocumentTextExtractorTest {

    @Test
    fun docxPreservesParagraphsAndTableCells() {
        val docx = zip(
            "word/document.xml" to """
                <?xml version="1.0" encoding="UTF-8"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:r><w:t>实验报告</w:t></w:r></w:p>
                    <w:p><w:r><w:t>测量结果：</w:t></w:r><w:r><w:tab/><w:t>12.5 mm</w:t></w:r></w:p>
                    <w:tbl>
                      <w:tr>
                        <w:tc><w:p><w:r><w:t>项目</w:t></w:r></w:p></w:tc>
                        <w:tc><w:p><w:r><w:t>数值</w:t></w:r></w:p></w:tc>
                      </w:tr>
                      <w:tr>
                        <w:tc><w:p><w:r><w:t>长度</w:t></w:r></w:p></w:tc>
                        <w:tc><w:p><w:r><w:t>12.5</w:t></w:r></w:p></w:tc>
                      </w:tr>
                    </w:tbl>
                  </w:body>
                </w:document>
            """.trimIndent()
        )

        val result = OfficeDocumentTextExtractor.extract("docx", docx)

        requireNotNull(result)
        assertEquals("Word 文档", result.label)
        assertEquals(1, result.partCount)
        assertTrue(result.text.contains("实验报告"))
        assertTrue(result.text.contains("测量结果："))
        assertTrue(result.text.contains("12.5 mm"))
        assertTrue(result.text.contains("项目"))
        assertTrue(result.text.contains("长度"))
    }

    @Test
    fun pptxOrdersSlidesByNumberAndKeepsPageMarkers() {
        val pptx = zip(
            "ppt/slides/slide2.xml" to """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp><p:txBody>
                    <a:p><a:r><a:t>第二页标题</a:t></a:r></a:p>
                    <a:p><a:r><a:t>第二页正文</a:t></a:r></a:p>
                  </p:txBody></p:sp></p:spTree></p:cSld>
                </p:sld>
            """.trimIndent(),
            "ppt/slides/slide1.xml" to """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp><p:txBody>
                    <a:p><a:r><a:t>第一页标题</a:t></a:r></a:p>
                  </p:txBody></p:sp></p:spTree></p:cSld>
                </p:sld>
            """.trimIndent()
        )

        val result = OfficeDocumentTextExtractor.extract("pptx", pptx)

        requireNotNull(result)
        assertEquals(2, result.partCount)
        assertEquals("PowerPoint · 2 页", result.label)
        assertTrue(result.text.indexOf("第一页标题") < result.text.indexOf("第二页标题"))
        assertTrue(result.text.contains("[第 1 页]"))
        assertTrue(result.text.contains("[第 2 页]"))
    }

    @Test
    fun xlsxReadsSharedStringsInlineStringsAndCellReferences() {
        val xlsx = zip(
            "xl/sharedStrings.xml" to """
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <si><t>姓名</t></si>
                  <si><t>分数</t></si>
                </sst>
            """.trimIndent(),
            "xl/workbook.xml" to """
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheets><sheet name="成绩单" sheetId="1" r:id="rId1"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"/></sheets>
                </workbook>
            """.trimIndent(),
            "xl/worksheets/sheet1.xml" to """
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="s"><v>0</v></c>
                      <c r="B1" t="s"><v>1</v></c>
                    </row>
                    <row r="2">
                      <c r="A2" t="inlineStr"><is><t>张三</t></is></c>
                      <c r="B2"><v>95</v></c>
                    </row>
                  </sheetData>
                </worksheet>
            """.trimIndent()
        )

        val result = OfficeDocumentTextExtractor.extract("xlsx", xlsx)

        requireNotNull(result)
        assertEquals("Excel · 1 个工作表", result.label)
        assertTrue(result.text.contains("工作表：成绩单"))
        assertTrue(result.text.contains("A1: 姓名"))
        assertTrue(result.text.contains("B1: 分数"))
        assertTrue(result.text.contains("A2: 张三"))
        assertTrue(result.text.contains("B2: 95"))
    }

    @Test
    fun odtExtractsParagraphText() {
        val odt = zip(
            "content.xml" to """
                <office:document-content
                  xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                  xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
                  <office:body><office:text>
                    <text:h>标题</text:h>
                    <text:p>第一段正文</text:p>
                    <text:p>第二段正文</text:p>
                  </office:text></office:body>
                </office:document-content>
            """.trimIndent()
        )

        val result = OfficeDocumentTextExtractor.extract("odt", odt)

        requireNotNull(result)
        assertTrue(result.text.contains("标题"))
        assertTrue(result.text.contains("第一段正文"))
        assertTrue(result.text.contains("第二段正文"))
    }

    @Test
    fun unsupportedExtensionReturnsNull() {
        assertNull(OfficeDocumentTextExtractor.extract("doc", zip("word/document.xml" to "<x/>")))
        assertNull(OfficeDocumentTextExtractor.extract("zip", zip("a.txt" to "hello")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun missingMainPartFailsWithClearMessage() {
        OfficeDocumentTextExtractor.extract("docx", zip("word/styles.xml" to "<x/>"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedZipFails() {
        OfficeDocumentTextExtractor.extract("docx", byteArrayOf(1, 2, 3, 4))
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
