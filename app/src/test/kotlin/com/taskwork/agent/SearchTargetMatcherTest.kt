package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.ocr.OcrLine
import com.taskwork.phone.ocr.OcrObservation
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTargetMatcherTest {

    @Test
    fun queryInSearchFieldAloneIsNotAResult() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(elementId = 2, text = "没有结果")
            )
        )
        assertEquals(0, SearchTargetMatcher.count(snapshot, "Developer options"))
    }

    @Test
    fun renderedResultRowCountsAsAHit() {
        val snapshot = testSnapshot(
            listOf(
                testNode(elementId = 1, text = "Developer options", clickable = true)
            )
        )
        assertEquals(1, SearchTargetMatcher.count(snapshot, "Developer options"))
    }

    @Test
    fun queryPlusResultStillCountsOneRenderedHit() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(elementId = 2, text = "Developer options", clickable = true)
            )
        )
        assertEquals(1, SearchTargetMatcher.count(snapshot, "Developer options"))
    }

    @Test
    fun queryWithNoResultMarkerIsASearchMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(elementId = 2, text = "没有结果")
            )
        )
        assertTrue(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options"))
    }

    @Test
    fun renderedResultPreventsSearchMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(elementId = 2, text = "没有结果"),
                testNode(elementId = 3, text = "Developer options", clickable = true)
            )
        )
        assertFalse(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options"))
    }

    @Test
    fun englishNoResultsMarkerIsRecognised() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(elementId = 2, text = "No results found")
            )
        )
        assertTrue(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options"))
    }

    @Test
    fun queryWithoutNoResultMarkerIsNotASearchMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                )
            )
        )
        assertFalse(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options"))
    }

    @Test
    fun matchingIgnoresCaseAndPunctuation() {
        val snapshot = testSnapshot(
            listOf(testNode(elementId = 1, text = "developer-options"))
        )
        assertEquals(1, SearchTargetMatcher.count(snapshot, "Developer options"))
    }
    @Test
    fun persistedQueryHeaderWithNoResultMarkerIsASearchMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    bounds = com.taskwork.phone.model.ScreenRect(140, 66, 883, 129)
                ),
                testNode(
                    elementId = 2,
                    text = "没有结果",
                    bounds = com.taskwork.phone.model.ScreenRect(0, 586, 1080, 671)
                )
            )
        )
        assertTrue(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options"))
    }

    @Test
    fun ocrTargetBelowHeaderBlocksNoResultMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(
                    elementId = 2,
                    text = "没有结果",
                    bounds = ScreenRect(0, 586, 1080, 671)
                )
            )
        )
        val ocr = OcrObservation(
            lines = listOf(
                OcrLine(
                    text = "Developer options",
                    confidence = 0.91f,
                    bounds = ScreenRect(0, 760, 1080, 860)
                )
            )
        )
        assertFalse(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options", ocr))
        assertTrue(
            SearchTargetMatcher.channelConflict(snapshot, "Developer options", ocr)
                ?.contains("OCR") == true
        )
    }

    @Test
    fun ocrTargetInHeaderDoesNotBlockNoResultMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(
                    elementId = 2,
                    text = "没有结果",
                    bounds = ScreenRect(0, 586, 1080, 671)
                )
            )
        )
        val ocr = OcrObservation(
            lines = listOf(
                OcrLine(
                    text = "Developer options",
                    confidence = 0.91f,
                    bounds = ScreenRect(0, 40, 1080, 110)
                )
            )
        )
        assertTrue(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options", ocr))
        assertNull(SearchTargetMatcher.channelConflict(snapshot, "Developer options", ocr))
    }

    @Test
    fun lowConfidenceOcrDoesNotBlockNoResultMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                testNode(elementId = 2, text = "没有结果")
            )
        )
        val ocr = OcrObservation(
            lines = listOf(
                OcrLine(
                    text = "Developer options",
                    confidence = 0.2f,
                    bounds = ScreenRect(0, 760, 1080, 860)
                )
            )
        )
        assertTrue(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options", ocr))
    }

    @Test
    fun headerQueryWithClickableResultIsNotASearchMiss() {
        val snapshot = testSnapshot(
            listOf(
                testNode(
                    elementId = 1,
                    text = "Developer options",
                    bounds = com.taskwork.phone.model.ScreenRect(140, 66, 883, 129)
                ),
                testNode(
                    elementId = 2,
                    text = "没有结果",
                    bounds = com.taskwork.phone.model.ScreenRect(0, 586, 1080, 671)
                ),
                testNode(
                    elementId = 3,
                    text = "Developer options",
                    clickable = true,
                    bounds = com.taskwork.phone.model.ScreenRect(0, 800, 1080, 900)
                )
            )
        )
        assertFalse(SearchTargetMatcher.isSearchMiss(snapshot, "Developer options"))
    }}
