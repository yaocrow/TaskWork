package com.taskwork.phone.capture

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ContentSignatureTest {

    private fun snapshotOf(
        generation: Long,
        foreground: String?,
        nodes: List<com.taskwork.phone.model.ScreenNode>
    ): ScreenSnapshot = ScreenSnapshot(
        screenId = "s$generation",
        generation = generation,
        foregroundPackage = foreground,
        orientation = 1,
        displayBounds = ScreenRect(0, 0, 1080, 2400),
        windows = emptyList(),
        flatNodes = nodes,
        truncated = false,
        nodeLimitReached = false,
        keyboardShown = false,
        capturedAtUptime = 0L
    )

    @Test
    fun identicalStructureHasSameSignature() {
        val nodes = listOf(
            testNode(elementId = 1, viewId = "id/a", text = "甲"),
            testNode(elementId = 2, viewId = "id/b", text = "乙")
        )
        val s1 = snapshotOf(1, "com.example", nodes)
        val s2 = snapshotOf(2, "com.example", nodes)
        assertEquals(ContentSignature.of(s1), ContentSignature.of(s2))
    }

    @Test
    fun textChangeChangesSignature() {
        val before = snapshotOf(
            1, "com.example",
            listOf(testNode(elementId = 1, viewId = "id/a", text = "旧文本"))
        )
        val after = snapshotOf(
            2, "com.example",
            listOf(testNode(elementId = 1, viewId = "id/a", text = "新文本"))
        )
        assertNotEquals(ContentSignature.of(before), ContentSignature.of(after))
    }

    @Test
    fun foregroundPackageChangeChangesSignature() {
        val nodes = listOf(testNode(elementId = 1, viewId = "id/a", text = "文本"))
        val s1 = snapshotOf(1, "com.one", nodes)
        val s2 = snapshotOf(2, "com.two", nodes)
        assertNotEquals(ContentSignature.of(s1), ContentSignature.of(s2))
    }
}
