package com.taskwork.phone.capture

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ElementMatcherTest {

    @Test
    fun matchesByResourceId() {
        val target = testNode(viewId = "id/submit", text = "提交").key
        val candidates = listOf(
            testNode(ref = 0, viewId = "id/submit", text = "提交", bounds = ScreenRect(0, 0, 100, 100))
        )
        val match = ElementMatcher.findBest(target, candidates)
        assertNotNull(match)
        assertEquals(0, match!!.node.ref)
    }

    @Test
    fun textMismatchSelectsCorrectRowAmongSameClass() {
        // Recycled list rows share class and bounds size but differ in text and position.
        val target = testNode(
            viewId = "id/row",
            text = "目标行",
            bounds = ScreenRect(0, 200, 200, 300)
        ).key
        val candidates = listOf(
            testNode(ref = 1, viewId = "id/row", text = "其他行",
                bounds = ScreenRect(0, 0, 200, 100)),
            testNode(ref = 2, viewId = "id/row", text = "目标行",
                bounds = ScreenRect(0, 200, 200, 300))
        )
        val match = ElementMatcher.findBest(target, candidates)
        assertNotNull(match)
        assertEquals(2, match!!.node.ref)
    }

    @Test
    fun returnsNullWhenNoCandidateResemblesTarget() {
        val target = testNode(viewId = "id/unique", text = "保存").key
        val candidates = listOf(
            testNode(ref = 0, className = "android.widget.ImageView",
                text = null, bounds = ScreenRect(0, 0, 40, 40))
        )
        assertNull(ElementMatcher.findBest(target, candidates))
    }

    @Test
    fun smallBoundsShiftStillResolves() {
        val target = testNode(
            viewId = "id/button", text = "确定",
            bounds = ScreenRect(0, 0, 100, 100)
        ).key
        // A 10px shift stays inside the same quantised grid (grid = 20).
        val shifted = testNode(
            ref = 3, viewId = "id/button", text = "确定",
            bounds = ScreenRect(0, 10, 100, 110)
        )
        assertNotNull(ElementMatcher.findBest(target, listOf(shifted)))
    }
}
