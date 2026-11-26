package com.taskwork.phone.ocr

import com.taskwork.phone.model.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTextAssemblerTest {

    private val display = ScreenRect(0, 0, 1080, 2400)

    private fun box(left: Int, top: Int, right: Int, bottom: Int) =
        DetBox(left, top, right, bottom, 0.9f)

    @Test
    fun mapsImageCoordinatesToScreenCoordinates() {
        val result = OcrTextAssembler.assemble(
            detections = listOf(box(10, 20, 110, 40)),
            decoded = listOf(DecodedText("第一题", 0.9f)),
            imageWidth = 540,
            imageHeight = 1200,
            displayBounds = display
        )
        assertEquals(1, result.lines.size)
        assertEquals(ScreenRect(20, 40, 220, 80), result.lines[0].bounds)
    }

    @Test
    fun dropsLowConfidenceLines() {
        val result = OcrTextAssembler.assemble(
            detections = listOf(box(10, 20, 110, 40)),
            decoded = listOf(DecodedText("噪声", 0.2f)),
            imageWidth = 540,
            imageHeight = 1200,
            displayBounds = display
        )
        assertTrue(result.lines.isEmpty())
    }

    @Test
    fun dropsDuplicatesAlreadyPresentInTree() {
        val result = OcrTextAssembler.assemble(
            detections = listOf(box(10, 20, 110, 40), box(10, 60, 110, 80)),
            decoded = listOf(DecodedText("第一题 求 3+5", 0.9f), DecodedText("第二题", 0.9f)),
            imageWidth = 540,
            imageHeight = 1200,
            displayBounds = display,
            treeTexts = listOf("第一题求35")
        )
        assertEquals(1, result.lines.size)
        assertEquals("第二题", result.lines[0].text)
    }

    @Test
    fun cleansWhitespaceAndControlCharacters() {
        assertEquals("a bc", OcrTextAssembler.clean("a\u3000 b\u0000c  "))
        assertEquals("a b", OcrTextAssembler.clean("a\u3000\u3000b"))
    }

    @Test
    fun punctuationOnlyLinesAreNotMeaningful() {
        assertFalse(OcrTextAssembler.hasMeaningfulCharacter("。。。！？"))
        assertTrue(OcrTextAssembler.hasMeaningfulCharacter("3+5=8"))
    }

    @Test
    fun respectsCharacterBudgetAndReportsTruncation() {
        val result = OcrTextAssembler.assemble(
            detections = listOf(box(0, 0, 100, 20), box(0, 30, 100, 50)),
            decoded = listOf(DecodedText("一二三四五", 0.9f), DecodedText("六七八九十", 0.9f)),
            imageWidth = 540,
            imageHeight = 1200,
            displayBounds = display,
            maxChars = 5
        )
        assertEquals(1, result.lines.size)
        assertTrue(result.truncated)
    }

    @Test
    fun invalidImageGeometryReturnsErrorInsteadOfThrowing() {
        val result = OcrTextAssembler.assemble(
            detections = emptyList(),
            decoded = emptyList(),
            imageWidth = 0,
            imageHeight = 0,
            displayBounds = display
        )
        assertNotNull(result.error)
        assertFalse(result.ok)
    }

    @Test
    fun boxIsClippedToDisplayBounds() {
        val mapped = OcrTextAssembler.toScreenRect(
            box(0, 0, 2000, 2000),
            scaleX = 2f,
            scaleY = 2f,
            displayBounds = display
        )
        assertEquals(1080, mapped.right)
        assertEquals(2400, mapped.bottom)
    }
}

