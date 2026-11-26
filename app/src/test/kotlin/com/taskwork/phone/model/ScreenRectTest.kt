package com.taskwork.phone.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRectTest {

    @Test
    fun computesDimensionsAndCenter() {
        val r = ScreenRect(10, 20, 110, 220)
        assertEquals(100, r.width)
        assertEquals(200, r.height)
        assertEquals(60, r.centerX)
        assertEquals(120, r.centerY)
        assertFalse(r.isEmpty)
        assertEquals(20000L, r.area)
    }

    @Test
    fun emptyRectHasZeroArea() {
        assertTrue(ScreenRect(0, 0, 0, 100).isEmpty)
        assertEquals(0L, ScreenRect(0, 0, 0, 100).area)
    }

    @Test
    fun containsUsesInclusiveTopLeftExclusiveBottomRight() {
        val r = ScreenRect(0, 0, 100, 100)
        assertTrue(r.contains(0, 0))
        assertTrue(r.contains(99, 99))
        assertFalse(r.contains(100, 100))
        assertFalse(r.contains(-1, 50))
    }

    @Test
    fun quantizedSnapsToGrid() {
        val r = ScreenRect(17, 23, 145, 191)
        val q = r.quantized(20)
        assertEquals(ScreenRect(0, 20, 140, 180), q)
    }

    @Test
    fun overlapRatioReflectsSharedArea() {
        val base = ScreenRect(0, 0, 100, 100)
        val half = ScreenRect(0, 0, 100, 50)
        // half is fully inside base: 100% of half is covered.
        assertEquals(1.0, base.overlapRatio(half), 0.0001)
        // Only half of base is covered by half.
        assertEquals(0.5, half.overlapRatio(base), 0.0001)
    }
}
