package com.taskwork.phone.ocr

import com.taskwork.phone.model.ScreenRect

/**
 * Turns raw detections + decoded strings into the final observation: cleans noise, maps
 * image pixels back to screen coordinates, removes text the accessibility tree already
 * supplied (no point paying prompt tokens twice), and enforces size bounds.
 *
 * Pure Kotlin and fully unit tested.
 */
object OcrTextAssembler {

    /** Below this mean character probability a line is usually model noise. */
    const val MIN_CONFIDENCE = 0.42f

    fun assemble(
        detections: List<DetBox>,
        decoded: List<DecodedText>,
        imageWidth: Int,
        imageHeight: Int,
        displayBounds: ScreenRect,
        treeTexts: List<String> = emptyList(),
        maxLines: Int = OcrLimits.MAX_LINES,
        maxChars: Int = OcrLimits.MAX_TEXT_CHARS
    ): OcrObservation {
        if (imageWidth <= 0 || imageHeight <= 0 || displayBounds.isEmpty) {
            return OcrObservation(error = "截图画幅无效")
        }
        val treeNormalized = treeTexts.mapNotNull(::normalizeForCompare)
            .filter { it.length >= 2 }
        val scaleX = displayBounds.width.toFloat() / imageWidth
        val scaleY = displayBounds.height.toFloat() / imageHeight
        val lines = ArrayList<OcrLine>(detections.size)
        var usedChars = 0
        var truncated = false

        for (index in detections.indices) {
            if (index >= decoded.size) break
            val box = detections[index]
            val raw = decoded[index]
            if (raw.confidence < MIN_CONFIDENCE) continue
            val text = clean(raw.text)
            if (text.isEmpty() || !hasMeaningfulCharacter(text)) continue
            val normalized = normalizeForCompare(text) ?: continue
            if (normalized.length >= 2 && treeNormalized.any { it.contains(normalized) }) continue
            if (lines.size >= maxLines || usedChars + text.length > maxChars) {
                truncated = true
                break
            }
            lines += OcrLine(
                text = text,
                confidence = raw.confidence,
                bounds = toScreenRect(box, scaleX, scaleY, displayBounds)
            )
            usedChars += text.length
        }

        return OcrObservation(
            lines = lines,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            truncated = truncated
        )
    }

    fun toScreenRect(
        box: DetBox,
        scaleX: Float,
        scaleY: Float,
        displayBounds: ScreenRect
    ): ScreenRect {
        val left = displayBounds.left + (box.left * scaleX).toInt()
        val top = displayBounds.top + (box.top * scaleY).toInt()
        val right = displayBounds.left + (box.right * scaleX).toInt()
        val bottom = displayBounds.top + (box.bottom * scaleY).toInt()
        return ScreenRect(
            left = left.coerceIn(displayBounds.left, displayBounds.right),
            top = top.coerceIn(displayBounds.top, displayBounds.bottom),
            right = right.coerceIn(displayBounds.left, displayBounds.right),
            bottom = bottom.coerceIn(displayBounds.top, displayBounds.bottom)
        )
    }

    /** Normalises whitespace and drops control characters that break JSON/prompt output. */
    fun clean(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (char in raw) {
            when {
                char == '\u3000' || char.isWhitespace() -> {
                    if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                }
                char.code < 0x20 || char.code == 0x7F -> Unit
                else -> sb.append(char)
            }
        }
        return sb.toString().trim()
    }

    /**
     * True when the line contains at least one letter, digit or CJK character. A line made
     * only of punctuation is almost always detector noise.
     */
    fun hasMeaningfulCharacter(text: String): Boolean = text.any { char ->
        char.isLetterOrDigit() || char.code in 0x4E00..0x9FFF || char.code in 0x3040..0x30FF
    }

    /** Comparison key: case/width/punctuation-insensitive, so OCR and tree duplicates match. */
    fun normalizeForCompare(text: String): String? {
        val sb = StringBuilder(text.length)
        for (char in text) {
            if (char.isLetterOrDigit()) sb.append(char.lowercaseChar())
        }
        return if (sb.length < 2) null else sb.toString()
    }
}
