package com.taskwork.agent

import com.taskwork.phone.ocr.OcrLine
import com.taskwork.phone.ocr.OcrObservation
import com.taskwork.phone.testNode
import com.taskwork.phone.model.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTargetResolverTest {

    private fun view(
        nodes: List<com.taskwork.phone.model.ScreenNode> = emptyList(),
        ocrLines: List<OcrLine> = emptyList()
    ): AgentObservation = testObservation(nodes).copy(
        ocr = OcrObservation(
            lines = ocrLines,
            imageWidth = 1080,
            imageHeight = 1920
        )
    )

    @Test
    fun clicksTheVisibleResultRowNotTheSearchBoxThatShowsIt() {
        val observation = view(
            nodes = listOf(
                testNode(
                    elementId = 1,
                    className = "android.widget.EditText",
                    text = "南宁东站",
                    editable = true,
                    clickable = true,
                    bounds = ScreenRect(0, 120, 1080, 200)
                ),
                testNode(
                    elementId = 2,
                    className = "android.widget.TextView",
                    text = "南宁东站",
                    clickable = true,
                    bounds = ScreenRect(0, 300, 1080, 390)
                )
            )
        )
        val target = TextTargetResolver.resolve(observation, "南宁东站")
        assertTrue(target != null)
        assertEquals(345, target!!.y)
        assertEquals("tree", target.source)
    }

    @Test
    fun fallsBackToOcrWhenTheTreeOnlyHasUnclickableText() {
        // This is the common WebView / Flutter result page: text is visible, but there is no
        // clickable node with a stable id. OCR coordinates must still be usable.
        val observation = view(
            ocrLines = listOf(
                OcrLine("南宁东站", 0.92f, ScreenRect(80, 420, 620, 470)),
                OcrLine("其他结果", 0.80f, ScreenRect(80, 520, 620, 570))
            )
        )
        val target = TextTargetResolver.resolve(observation, "南宁东站")
        assertTrue(target != null)
        assertEquals("ocr", target!!.source)
        assertEquals((80 + 620) / 2, target.x)
        assertEquals((420 + 470) / 2, target.y)
    }

    @Test
    fun ignoresTextInsideAnEditableFieldEvenWhenOcrSeesIt() {
        val observation = view(
            nodes = listOf(
                testNode(
                    className = "android.widget.EditText",
                    text = "目标关键词",
                    editable = true,
                    bounds = ScreenRect(0, 100, 1080, 220)
                )
            ),
            ocrLines = listOf(
                OcrLine("目标关键词", 0.95f, ScreenRect(20, 120, 900, 200)),
                OcrLine("目标关键词 搜索结果", 0.92f, ScreenRect(40, 260, 900, 320))
            )
        )
        val target = TextTargetResolver.resolve(observation, "目标关键词")
        assertTrue(target != null)
        assertEquals(290, target!!.y)
    }

    @Test
    fun indexSelectsTheSecondMatchingRow() {
        val observation = view(
            nodes = listOf(
                testNode(
                    elementId = 1,
                    text = "项目甲",
                    clickable = true,
                    bounds = ScreenRect(0, 300, 1080, 380)
                ),
                testNode(
                    elementId = 2,
                    text = "项目乙",
                    clickable = true,
                    bounds = ScreenRect(0, 420, 1080, 500)
                )
            )
        )
        val second = TextTargetResolver.resolve(observation, "项目", index = 2)
        assertTrue(second != null)
        assertEquals(460, second!!.y)
    }

    @Test
    fun exactMatchDoesNotPickALongerLabel() {
        val observation = view(
            nodes = listOf(
                testNode(
                    text = "查看详情",
                    clickable = true,
                    bounds = ScreenRect(0, 300, 1080, 380)
                ),
                testNode(
                    text = "查看详情并返回",
                    clickable = true,
                    bounds = ScreenRect(0, 420, 1080, 500)
                )
            )
        )
        val exact = TextTargetResolver.resolve(observation, "查看详情", exact = true)
        assertTrue(exact != null)
        assertEquals(340, exact!!.y)
    }

    @Test
    fun prefersTheResultRowOverTheTopSearchBarShowingTheSameQuery() {
        // WebView search pages often expose no editable flag for the top bar. Both the bar and
        // the result row carry the same text; tapping the bar again would never navigate.
        val observation = view(
            ocrLines = listOf(
                OcrLine("南宁东站", 0.96f, ScreenRect(60, 80, 900, 146)),
                OcrLine("南宁东站", 0.93f, ScreenRect(60, 420, 900, 486))
            )
        )
        val top = TextTargetResolver.resolve(observation, "南宁东站")
        assertEquals(113, top!!.y)
        val result = TextTargetResolver.resolve(
            observation,
            "南宁东站",
            preferResultsOverTopBar = true
        )
        assertEquals(453, result!!.y)
    }

    @Test
    fun matchesLabelsWithDifferentSpacing() {
        val observation = view(
            nodes = listOf(
                testNode(
                    elementId = 1,
                    text = "列表条目 12",
                    clickable = true,
                    bounds = ScreenRect(0, 300, 1080, 380)
                )
            )
        )
        val target = TextTargetResolver.resolve(observation, "列表条目12")
        assertTrue(target != null)
        assertEquals(340, target!!.y)
    }

    @Test
    fun missingLabelReturnsNullInsteadOfGuessing() {
        assertNull(TextTargetResolver.resolve(view(), "不存在的按钮"))
    }
}
