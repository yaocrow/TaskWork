package com.taskwork.phone.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DbDetPostProcessorTest {

    private fun map(width: Int, height: Int, vararg fills: IntArray): FloatArray {
        val values = FloatArray(width * height)
        // fills are [left, top, right, bottom] in half-open coordinates.
        for (box in fills) {
            for (y in box[1] until box[3]) {
                for (x in box[0] until box[2]) {
                    values[y * width + x] = 0.95f
                }
            }
        }
        return values
    }

    @Test
    fun detectsTwoSeparateTextLines() {
        val values = map(
            200, 120,
            intArrayOf(10, 10, 90, 30),
            intArrayOf(10, 60, 150, 80)
        )
        val boxes = DbDetPostProcessor.detect(
            values, 200, 120,
            DbParams(unclipRatio = 0f, minArea = 4, minSize = 3)
        )
        assertEquals(2, boxes.size)
        // Reading order: first row then second row.
        assertEquals(10, boxes[0].left)
        assertEquals(10, boxes[0].top)
        assertEquals(90, boxes[0].right)
        assertEquals(30, boxes[0].bottom)
        assertEquals(60, boxes[1].top)
    }

    @Test
    fun unclipExpandsBoxByAreaOverPerimeterTimesRatio() {
        // 100x40 box, ratio 2.0 -> d = 4000 * 2 / 280 = 28.57 -> 28 px on each side.
        val box = DetBox(100, 100, 200, 140, 0.9f)
        val expanded = DbDetPostProcessor.unclip(box, 2.0f, 1000, 1000)
        assertEquals(72, expanded.left)
        assertEquals(72, expanded.top)
        assertEquals(228, expanded.right)
        assertEquals(168, expanded.bottom)
    }

    @Test
    fun unclipClipsToImageBounds() {
        val expanded = DbDetPostProcessor.unclip(DetBox(2, 2, 12, 12, 0.9f), 3f, 20, 20)
        assertEquals(0, expanded.left)
        assertEquals(0, expanded.top)
        assertEquals(19, expanded.right)
        assertEquals(19, expanded.bottom)
    }

    @Test
    fun noiseBelowThresholdIsIgnored() {
        val values = FloatArray(50 * 50) { 0.10f }
        val boxes = DbDetPostProcessor.detect(values, 50, 50)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun lowScoreBoxIsDroppedEvenWhenBinary() {
        // 0.32 is above the binarisation threshold but below the box score threshold.
        val values = FloatArray(50 * 50)
        for (y in 10 until 20) for (x in 10 until 30) values[y * 50 + x] = 0.32f
        val boxes = DbDetPostProcessor.detect(
            values, 50, 50,
            DbParams(binaryThreshold = 0.3f, boxThreshold = 0.55f, minArea = 4)
        )
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun piecesOnTheSameBaselineAreMerged() {
        val values = map(
            200, 60,
            intArrayOf(10, 20, 60, 40),
            intArrayOf(70, 20, 120, 40)
        )
        val boxes = DbDetPostProcessor.detect(
            values, 200, 60,
            DbParams(unclipRatio = 0f, minArea = 4, minSize = 3)
        )
        assertEquals(1, boxes.size)
        assertEquals(10, boxes[0].left)
        assertEquals(120, boxes[0].right)
    }

    @Test
    fun differentRowsAreNotMerged() {
        val values = map(
            200, 120,
            intArrayOf(10, 10, 90, 30),
            intArrayOf(10, 40, 90, 60)
        )
        val boxes = DbDetPostProcessor.detect(
            values, 200, 120,
            DbParams(unclipRatio = 0f, minArea = 4, minSize = 3)
        )
        assertEquals(2, boxes.size)
    }

    @Test
    fun readingOrderGroupsVisualLinesThenLeftToRight() {
        val boxes = listOf(
            DetBox(200, 100, 260, 130, 0.9f),
            DetBox(10, 104, 90, 134, 0.9f),
            DetBox(10, 10, 90, 40, 0.9f),
            DetBox(100, 12, 180, 42, 0.9f)
        )
        val ordered = DbDetPostProcessor.orderForReading(boxes)
        assertEquals(listOf(10, 100, 10, 200), ordered.map { it.left })
    }
}




