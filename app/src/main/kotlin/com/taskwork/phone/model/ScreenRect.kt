package com.taskwork.phone.model

/**
 * Immutable screen rectangle in pixels. Coordinates are absolute screen coordinates
 * as reported by AccessibilityNodeInfo.getBoundsInScreen. Left/top are inclusive,
 * right/bottom exclusive.
 */
data class ScreenRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0
    val area: Long get() = if (isEmpty) 0L else width.toLong() * height.toLong()

    fun contains(x: Int, y: Int): Boolean =
        x >= left && x < right && y >= top && y < bottom

    fun intersect(other: ScreenRect): ScreenRect = ScreenRect(
        left = maxOf(left, other.left),
        top = maxOf(top, other.top),
        right = minOf(right, other.right),
        bottom = minOf(bottom, other.bottom)
    )

    /** Share of [other]'s area that overlaps this rectangle; 1.0 means fully covered. */
    fun overlapRatio(other: ScreenRect): Double {
        val i = intersect(other)
        if (i.isEmpty || other.isEmpty) return 0.0
        return i.area.toDouble() / other.area.toDouble()
    }

    /**
     * Bounds quantised to a coarse grid so harmless sub-pixel / tiny re-layout changes
     * do not invalidate element matching.
     */
    fun quantized(grid: Int): ScreenRect {
        if (grid <= 1) return this
        return ScreenRect(
            left = left / grid * grid,
            top = top / grid * grid,
            right = right / grid * grid,
            bottom = bottom / grid * grid
        )
    }

    override fun toString(): String = "$left,$top,$right,$bottom"
}
