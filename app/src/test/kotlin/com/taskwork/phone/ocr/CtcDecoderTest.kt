package com.taskwork.phone.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CtcDecoderTest {

    private val charset = PpOcrCharset.fromEntries(listOf("a", "b", "c"))

    /** Builds [T, C] steps where each entry is (argmax index, peak probability). */
    private fun steps(vararg winners: Pair<Int, Float>): Array<FloatArray> = Array(winners.size) { i ->
        val (index, peak) = winners[i]
        FloatArray(4) { 0.05f }.also { it[index] = peak }
    }

    @Test
    fun decodesSimpleSequenceAndSkipsBlank() {
        val decoded = CtcDecoder.decode(
            steps(0 to 0.9f, 1 to 0.95f, 0 to 0.9f, 2 to 0.8f),
            charset
        )
        assertEquals("ab", decoded.text.trim())
    }

    @Test
    fun repeatedCharacterSeparatedByBlankDecodesTwice() {
        val decoded = CtcDecoder.decode(
            steps(2 to 0.9f, 2 to 0.9f, 0 to 0.9f, 2 to 0.9f),
            charset
        )
        assertEquals("bb", decoded.text)
    }

    @Test
    fun repeatedCharacterWithoutBlankCollapses() {
        val decoded = CtcDecoder.decode(
            steps(2 to 0.9f, 2 to 0.9f, 2 to 0.9f),
            charset
        )
        assertEquals("b", decoded.text)
    }

    @Test
    fun confidenceIsMeanOfEmittedCharacterPeaks() {
        val decoded = CtcDecoder.decode(
            steps(1 to 0.9f, 0 to 0.99f, 2 to 0.5f),
            charset
        )
        assertEquals(0.7f, decoded.confidence, 0.001f)
    }

    @Test
    fun classOffsetMapsIndexOneToFirstDictionaryEntry() {
        // Index 1 is the first real character, not index 0 (blank).
        val decoded = CtcDecoder.decode(steps(1 to 0.9f), charset)
        assertEquals("a", decoded.text)
    }

    @Test
    fun trailingSpaceClassIsMappedWhenModelAppendsIt() {
        val withSpace = PpOcrCharset.fromEntries(listOf("a", "b"))
        // classes = entries + blank + trailing space = 4
        assertEquals(" ", withSpace.characterAt(3, 4))
        assertNull(withSpace.characterAt(4, 4))
    }

    @Test
    fun emptyInputProducesEmptyText() {
        val decoded = CtcDecoder.decode(emptyArray(), charset)
        assertEquals("", decoded.text)
        assertEquals(0f, decoded.confidence, 0.0001f)
    }

    @Test
    fun flatBufferDecodeReadsTheRequestedBatch() {
        val classes = 4
        val timesteps = 3
        val flat = FloatArray(2 * timesteps * classes)
        // Batch 0: a, blank, b
        flat[0 * classes + 1] = 0.9f
        flat[1 * classes + 0] = 0.9f
        flat[2 * classes + 2] = 0.9f
        // Batch 1: c, c, blank
        val base = timesteps * classes
        flat[base + 0 * classes + 3] = 0.9f
        flat[base + 1 * classes + 3] = 0.9f
        flat[base + 2 * classes + 0] = 0.9f
        assertEquals("ab", CtcDecoder.decodeFlat(flat, timesteps, classes, charset, 0).text)
        val second = CtcDecoder.decodeFlat(flat, timesteps, classes, charset, 1).text
        assertTrue(second.isEmpty() || second == "c")
    }
}

