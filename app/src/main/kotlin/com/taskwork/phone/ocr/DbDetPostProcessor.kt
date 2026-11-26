package com.taskwork.phone.ocr

/**
 * One detected text region in image pixels (already unclipped back to the full image).
 * Axis-aligned: phone screenshots are almost always horizontal text, and an axis-aligned box
 * is exact for a horizontal line while costing a fraction of a full min-area-rect + polygon
 * unclip implementation.
 */
data class DetBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val score: Float
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Long get() = width.toLong() * height
    val centerY: Int get() = (top + bottom) / 2
}

data class DbParams(
    /** Pixel is text when the probability map is above this. */
    val binaryThreshold: Float = 0.30f,
    /** Detections whose mean probability is below this are discarded. */
    val boxThreshold: Float = 0.55f,
    /** DB unclip ratio: expands the shrunk text region back to the real glyph extent. */
    val unclipRatio: Float = 1.60f,
    /** Minimum side of a detection, in detector pixels. */
    val minSize: Int = 3,
    /** Minimum connected pixels; drops salt-and-pepper noise from the probability map. */
    val minArea: Int = 8
)

/**
 * DB (Differentiable Binarization) post-processing without OpenCV.
 *
 * PaddleOCR's reference implementation uses cv2.findContours + pyclipper. For screenshots the
 * text regions are horizontal rectangles, so 8-connected component labelling plus an
 * axis-aligned unclip produces the same boxes with far less native code and no extra
 * dependency. The maths is exact for axis-aligned rectangles: Pyclipper's offset of a
 * rectangle by d grows each side by d, and d = area * ratio / perimeter.
 *
 * Pure Kotlin, unit tested against synthetic probability maps.
 */
object DbDetPostProcessor {

    fun detect(
        prob: FloatArray,
        width: Int,
        height: Int,
        params: DbParams = DbParams()
    ): List<DetBox> {
        require(width > 0 && height > 0) { "empty probability map" }
        require(prob.size >= width * height) { "probability map smaller than $width x $height" }

        val total = width * height
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val raw = ArrayList<DetBox>(32)

        for (start in 0 until total) {
            if (visited[start] || prob[start] < params.binaryThreshold) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var minX = width
            var minY = height
            var maxX = -1
            var maxY = -1
            var count = 0
            var sum = 0f
            while (head < tail) {
                val index = queue[head++]
                val x = index % width
                val y = index / width
                count++
                sum += prob[index]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                // 8-connected neighbourhood: diagonal strokes must stay in one region.
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= height) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx < 0 || nx >= width) continue
                        val n = ny * width + nx
                        if (!visited[n] && prob[n] >= params.binaryThreshold) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                }
            }
            if (count < params.minArea) continue
            val score = sum / count
            if (score < params.boxThreshold) continue
            val boxW = maxX - minX + 1
            val boxH = maxY - minY + 1
            if (boxW < params.minSize || boxH < params.minSize) continue
            raw += DetBox(minX, minY, maxX + 1, maxY + 1, score)
        }

        return orderForReading(mergeFragments(raw.map { unclip(it, params.unclipRatio, width, height) }))
    }

    /** Expands a shrunk DB region back to glyph extent, clipped to the image. */
    fun unclip(box: DetBox, ratio: Float, width: Int, height: Int): DetBox {
        val w = box.width
        val h = box.height
        if (w <= 0 || h <= 0) return box
        val perimeter = 2f * (w + h)
        if (perimeter <= 0f) return box
        val distance = (w.toFloat() * h.toFloat()) * ratio / perimeter
        val dx = distance.toInt()
        val dy = distance.toInt()
        val left = (box.left - dx).coerceIn(0, width)
        val top = (box.top - dy).coerceIn(0, height)
        val right = (box.right + dx).coerceIn(0, width)
        val bottom = (box.bottom + dy).coerceIn(0, height)
        if (right - left <= 0 || bottom - top <= 0) return box
        return DetBox(left, top, right, bottom, box.score)
    }

    /**
     * Re-joins a single text line that the probability map split into pieces (common when a
     * colon or a space has low confidence). Only merges when the pieces are clearly on the
     * same baseline, so two separate rows are never glued together.
     */
    fun mergeFragments(boxes: List<DetBox>): List<DetBox> {
        if (boxes.size <= 1) return boxes
        val sorted = boxes.sortedWith(compareBy({ it.top }, { it.left }))
        val merged = ArrayList<DetBox>(sorted.size)
        for (box in sorted) {
            var current = box
            var absorbed = true
            while (absorbed) {
                absorbed = false
                val it = merged.iterator()
                while (it.hasNext()) {
                    val other = it.next()
                    if (sameLine(current, other)) {
                        current = union(current, other)
                        it.remove()
                        absorbed = true
                    }
                }
            }
            merged += current
        }
        return merged
    }

    private fun sameLine(a: DetBox, b: DetBox): Boolean {
        val overlapTop = maxOf(a.top, b.top)
        val overlapBottom = minOf(a.bottom, b.bottom)
        val overlap = overlapBottom - overlapTop
        if (overlap <= 0) return false
        val minHeight = minOf(a.height, b.height)
        if (minHeight <= 0) return false
        // Baseline must overlap almost completely.
        if (overlap.toFloat() / minHeight < 0.70f) return false
        val gap = when {
            a.right <= b.left -> b.left - a.right
            b.right <= a.left -> a.left - b.right
            else -> 0
        }
        return gap <= (minHeight * 0.9f).toInt()
    }

    private fun union(a: DetBox, b: DetBox): DetBox {
        val areaA = a.area.toFloat()
        val areaB = b.area.toFloat()
        val total = areaA + areaB
        val score = if (total <= 0f) maxOf(a.score, b.score)
        else (a.score * areaA + b.score * areaB) / total
        return DetBox(
            left = minOf(a.left, b.left),
            top = minOf(a.top, b.top),
            right = maxOf(a.right, b.right),
            bottom = maxOf(a.bottom, b.bottom),
            score = score
        )
    }

    /**
     * Reading order: top-to-bottom by visual line, left-to-right inside a line. Bucketing by
     * a fraction of the median line height tolerates the small baseline jitter that comes from
     * mixed font sizes, which a strict sort by top would scramble.
     */
    fun orderForReading(boxes: List<DetBox>): List<DetBox> {
        if (boxes.size <= 1) return boxes
        val heights = boxes.map { it.height }.sorted()
        val median = heights[heights.size / 2].coerceAtLeast(4)
        val bucket = (median * 0.65f).toInt().coerceAtLeast(4)
        return boxes.sortedWith(
            compareBy({ it.centerY / bucket }, { it.left })
        )
    }
}
