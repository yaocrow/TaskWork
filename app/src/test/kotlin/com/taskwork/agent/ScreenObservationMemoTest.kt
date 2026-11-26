package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenObservationMemoTest {

    private fun rows(
        count: Int,
        from: Int = 1,
        textPrefix: String = "选项",
        clickable: Boolean = true,
        checkable: Boolean = false,
        checked: Boolean = false
    ) = (from until from + count).map { index ->
        testNode(
            ref = index,
            elementId = index,
            viewId = "com.demo:id/row$index",
            className = if (checkable) "android.widget.CheckBox" else "android.widget.Button",
            text = "$textPrefix$index",
            clickable = clickable,
            checkable = checkable,
            checked = checked,
            bounds = ScreenRect(
                0,
                (index - 1) * 20,
                1080,
                (index - 1) * 20 + 18
            )
        )
    }

    private fun observation(nodes: List<com.taskwork.phone.model.ScreenNode>, generation: Long = 1L) =
        testObservation(nodes, generation = generation)

    @Test
    fun firstStepIsFullThenSamePageIsDeltaWithElementIds() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val nodes = rows(24)

        val first = memo.next(observation(nodes, 1), stepNo = 1)
        assertEquals(ObservationPromptMode.FULL, first.mode)

        val second = memo.next(observation(nodes, 2), stepNo = 2)
        assertEquals(ObservationPromptMode.DELTA, second.mode)
        assertTrue(second.block.contains("屏幕增量观测"))
        assertTrue(second.block.contains("未变化可操作元素索引"))
        assertTrue(second.block.contains("[#7] 选项7"))
        // The compact index must not re-print the full tap coordinates.
        assertFalse(second.block.contains("@("))
    }

    @Test
    fun changedElementIsReportedWithItsCurrentIdAndState() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val before = rows(5, checkable = true, checked = false)
        val after = rows(5, checkable = true, checked = false).toMutableList()
        val changed = testNode(
            ref = 4,
            elementId = 4,
            viewId = "com.demo:id/row4",
            className = "android.widget.CheckBox",
            text = "选项4",
            clickable = true,
            checkable = true,
            checked = true,
            bounds = ScreenRect(0, 60, 1080, 78)
        )
        after[3] = changed

        memo.next(observation(before, 1), stepNo = 1)
        val delta = memo.next(observation(after, 2), stepNo = 2)

        assertEquals(ObservationPromptMode.DELTA, delta.mode)
        assertTrue(delta.block.contains("变化 [#4]"))
        assertTrue(delta.block.contains("选项4 → 选项4"))
        assertTrue(delta.block.contains("已勾选"))
        assertEquals(1, delta.changedElements)
    }

    @Test
    fun addedAndRemovedElementsAreReported() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val before = rows(40)
        // Keep the element count and the first 32 identities unchanged; only the tail
        // changes. PageFingerprint therefore stays the same and this is a real delta.
        val after = rows(39, from = 1) + rows(1, from = 41)
        memo.next(observation(before, 1), stepNo = 1)
        val delta = memo.next(observation(after, 2), stepNo = 2)

        assertEquals(ObservationPromptMode.DELTA, delta.mode)
        assertTrue(delta.block.contains("新增 "))
        assertTrue(delta.block.contains("[#41]"))
        assertTrue(delta.block.contains("已消失 [#40]"))
    }

    @Test
    fun structuralPageChangeForcesFull() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        memo.next(observation(rows(5), 1), stepNo = 1)
        val changedPage = memo.next(observation(rows(6), 2), stepNo = 2)
        assertEquals(ObservationPromptMode.FULL, changedPage.mode)
    }

    @Test
    fun periodicFullRefreshOnlyWhenScreenChanged() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 3)
        val nodes = rows(4)
        assertEquals(ObservationPromptMode.FULL, memo.next(observation(nodes, 1), 1).mode)
        assertEquals(ObservationPromptMode.DELTA, memo.next(observation(nodes, 2), 2).mode)
        assertEquals(ObservationPromptMode.DELTA, memo.next(observation(nodes, 3), 3).mode)

        val forced = memo.next(observation(nodes, 4), 4, forceFull = true)
        assertEquals(ObservationPromptMode.FULL, forced.mode)

        val changedMemo = ScreenObservationMemo(fullRefreshEvery = 3)
        assertEquals(ObservationPromptMode.FULL, changedMemo.next(observation(nodes, 1), 1).mode)
        assertEquals(ObservationPromptMode.DELTA, changedMemo.next(observation(nodes, 2), 2).mode)
        assertEquals(
            ObservationPromptMode.FULL,
            changedMemo.next(observation(rows(5), 3), 3).mode
        )
    }

    @Test
    fun denseTextPageKeepsFullTextInDeltaToAvoidLosingQuestionContent() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val longText = "这是一段需要完整阅读的题目材料，".repeat(160)
        val nodes = rows(6).mapIndexed { index, node ->
            if (index == 0) {
                testNode(
                    ref = 1,
                    elementId = 1,
                    viewId = "com.demo:id/question",
                    className = "android.widget.TextView",
                    text = longText,
                    bounds = ScreenRect(0, 0, 1080, 200)
                )
            } else {
                node
            }
        }
        memo.next(observation(nodes, 1), stepNo = 1)
        val delta = memo.next(observation(nodes, 2), stepNo = 2)

        assertEquals(ObservationPromptMode.DELTA, delta.mode)
        assertEquals("full", delta.textMode)
        assertTrue(delta.block.contains("本页文字较多，保留全量"))
        assertTrue(delta.block.contains("这是一段需要完整阅读的题目材料"))
    }

    @Test
    fun deltaSkipsRedundantPriorPageSnapshotsButFullKeepsThem() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val nodes = rows(6)
        val observation = observation(nodes, 1)
        val marker = "PRIOR_PAGE_SNAPSHOT_MARKER"

        val full = ScreenPromptBuilder.buildRequest(
            task = "打开设置",
            observation = observation,
            stepNo = 1,
            feedback = "",
            priorPageEvidence = listOf(marker)
        )
        assertTrue(full.messages.last().content.contains(marker))

        memo.next(observation, stepNo = 1)
        val deltaPrompt = memo.next(observation(nodes, 2), stepNo = 2)
        val delta = ScreenPromptBuilder.buildRequest(
            task = "打开设置",
            observation = observation(nodes, 2),
            stepNo = 2,
            feedback = "",
            priorPageEvidence = listOf(marker),
            observationPrompt = deltaPrompt
        )
        assertFalse(delta.messages.last().content.contains(marker))
        assertTrue(delta.messages.last().content.contains("屏幕增量观测"))
    }

    @Test
    fun unlabelledIndexEntryKeepsAClassAndTapPoint() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val node = testNode(
            ref = 2,
            elementId = 2,
            viewId = "com.demo:id/blank_control",
            className = "android.view.View",
            clickable = true,
            bounds = ScreenRect(100, 200, 300, 400)
        )
        val observation = observation(listOf(node), 1)
        memo.next(observation, stepNo = 1)
        val delta = memo.next(observation(listOf(node), 2), stepNo = 2)

        assertEquals(ObservationPromptMode.DELTA, delta.mode)
        assertTrue(delta.block.contains("[#2] View @(200,300)"))
    }
    @Test
    fun deltaObservationBlockIsAtLeastHalfSmallerThanFullObservationBlock() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val nodes = rows(60)
        val observation = observation(nodes, 1)

        val fullBlock = ScreenPromptBuilder.fullObservationBlock(observation)
        memo.next(observation, stepNo = 1)
        val delta = memo.next(observation(nodes, 2), stepNo = 2)

        assertEquals(ObservationPromptMode.DELTA, delta.mode)
        assertTrue(
            "full=${fullBlock.length} delta=${delta.block.length}",
            delta.block.length <= fullBlock.length / 2
        )
    }

    @Test
    fun deltaRequestKeepsElementIdsAndDropsMostOfTheFullPrompt() {
        val memo = ScreenObservationMemo(fullRefreshEvery = 10)
        val nodes = rows(60, textPrefix = "设置项")
        val task = "打开设置并找到 Wi-Fi"
        val observation = observation(nodes, 1)

        val full = ScreenPromptBuilder.buildRequest(
            task = task,
            observation = observation,
            stepNo = 1,
            feedback = ""
        )
        memo.next(observation, stepNo = 1)
        val deltaPrompt = memo.next(observation(nodes, 2), stepNo = 2)
        val delta = ScreenPromptBuilder.buildRequest(
            task = task,
            observation = observation(nodes, 2),
            stepNo = 2,
            feedback = "",
            history = listOf("第1步 等待页面响应"),
            observationPrompt = deltaPrompt
        )

        val fullUser = full.messages.last().content
        val deltaUser = delta.messages.last().content
        assertTrue(deltaUser.contains("[#60] 设置项60"))
        assertTrue(
            "fullUser=${fullUser.length} deltaUser=${deltaUser.length}",
            deltaUser.length <= fullUser.length / 2
        )
    }
}
