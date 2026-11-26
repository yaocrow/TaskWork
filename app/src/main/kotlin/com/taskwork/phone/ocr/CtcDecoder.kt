package com.taskwork.phone.ocr

data class DecodedText(val text: String, val confidence: Float)

/**
 * PP-OCR character table.
 *
 * The model emits one class per dictionary entry plus a CTC blank at index 0. Some exports
 * additionally append a space class at the end, so the mapping is resolved from the actual
 * output width instead of assuming one layout: getting this wrong shifts every character by
 * one, which is exactly the kind of silent, hard-to-debug bug that makes local OCR look
 * "inaccurate".
 */
class PpOcrCharset private constructor(
    val entries: List<String>,
    /** 1 when index 0 is the CTC blank, 0 for layouts without a blank class. */
    val offset: Int
) {
    fun characterAt(index: Int, classCount: Int): String? {
        if (offset == 1 && index == 0) return null
        val lookup = index - offset
        if (lookup in entries.indices) return entries[lookup]
        // Trailing space class present only in some PP-OCR exports.
        if (index == entries.size + offset && classCount >= entries.size + offset + 1) return " "
        return null
    }

    companion object {
        fun load(lines: List<String>): PpOcrCharset = fromEntries(
            lines.map { it.removeSuffix("\r") }.filterIndexed { index, line ->
                // Keep a whitespace-only first entry (PP-OCR uses it as the space glyph),
                // drop accidental blank lines elsewhere.
                index == 0 || line.isNotEmpty()
            }
        )

        fun fromEntries(entries: List<String>): PpOcrCharset {
            require(entries.isNotEmpty()) { "empty OCR charset" }
            return PpOcrCharset(entries, offset = 1)
        }
    }
}

/**
 * Greedy CTC decoding: argmax per timestep, collapse repeats, drop blanks.
 *
 * Pure Kotlin; unit tested with hand-built probability matrices including repeated glyphs and
 * the blank-separated duplicate case ("好 好" must decode to two characters, not one).
 */
object CtcDecoder {

    fun decode(
        timesteps: Array<FloatArray>,
        charset: PpOcrCharset,
        classCount: Int = timesteps.firstOrNull()?.size ?: 0
    ): DecodedText {
        if (timesteps.isEmpty() || classCount <= 0) return DecodedText("", 0f)
        val sb = StringBuilder()
        var previous = -1
        var confidenceSum = 0f
        var characters = 0
        for (step in timesteps) {
            var best = 0
            var bestValue = step[0]
            for (c in 1 until minOf(classCount, step.size)) {
                if (step[c] > bestValue) {
                    bestValue = step[c]
                    best = c
                }
            }
            if (best != previous) {
                charset.characterAt(best, classCount)?.let { char ->
                    sb.append(char)
                    confidenceSum += bestValue
                    characters++
                }
            }
            previous = best
        }
        val confidence = if (characters == 0) 0f else confidenceSum / characters
        return DecodedText(sb.toString(), confidence)
    }

    /** Convenience overload for a flat [batch, time, class] buffer. */
    fun decodeFlat(
        probs: FloatArray,
        timesteps: Int,
        classCount: Int,
        charset: PpOcrCharset,
        batchIndex: Int = 0
    ): DecodedText {
        if (timesteps <= 0 || classCount <= 0) return DecodedText("", 0f)
        val base = batchIndex * timesteps * classCount
        if (base < 0 || base + timesteps * classCount > probs.size) return DecodedText("", 0f)
        val steps = Array(timesteps) { t ->
            val offset = base + t * classCount
            probs.copyOfRange(offset, offset + classCount)
        }
        return decode(steps, charset, classCount)
    }
}
