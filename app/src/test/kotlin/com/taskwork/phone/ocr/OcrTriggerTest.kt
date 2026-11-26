package com.taskwork.phone.ocr

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.testNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTriggerTest {

    private fun snapshot(nodes: List<com.taskwork.phone.model.ScreenNode>): ScreenSnapshot =
        ScreenSnapshot(
            screenId = "s",
            generation = 1L,
            foregroundPackage = "com.demo",
            orientation = 0,
            displayBounds = ScreenRect(0, 0, 1080, 2400),
            windows = emptyList(),
            flatNodes = nodes,
            truncated = false,
            nodeLimitReached = false,
            keyboardShown = false,
            capturedAtUptime = 0L
        )

    @Test
    fun sparseScreenTriggersOcr() {
        val screen = snapshot(
            listOf(testNode(text = "确定", bounds = ScreenRect(0, 0, 200, 80)))
        )
        assertTrue(OcrTrigger.shouldRun(screen))
    }

    @Test
    fun emptyCanvasScreenTriggersOcr() {
        assertTrue(OcrTrigger.shouldRun(snapshot(emptyList())))
    }

    @Test
    fun textRichScreenSkipsOcr() {
        val big = "这是一段很长的题目文字，用来模拟无障碍树已经完整描述界面的情况。".repeat(4)
        val screen = snapshot(
            listOf(
                testNode(text = big, bounds = ScreenRect(0, 0, 1080, 600)),
                testNode(text = "请输入答案", bounds = ScreenRect(0, 620, 1080, 700))
            )
        )
        assertFalse(OcrTrigger.shouldRun(screen))
    }

    @Test
    fun labeledSettingsListSkipsOcr() {
        val rows = (0 until 12).map { index ->
            testNode(
                text = "网络和互联网设置",
                bounds = ScreenRect(0, index * 140, 1080, index * 140 + 120)
            )
        }
        assertFalse(OcrTrigger.shouldRun(snapshot(rows)))
    }

    @Test
    fun largeImageWithLittleTextTriggersOcr() {
        val screen = snapshot(
            listOf(
                testNode(
                    className = "android.widget.ImageView",
                    bounds = ScreenRect(0, 100, 1080, 1600)
                ),
                testNode(text = "第 3 题", bounds = ScreenRect(0, 1620, 400, 1700)),
                testNode(text = "提交", bounds = ScreenRect(700, 1620, 1000, 1700))
            )
        )
        assertTrue(OcrTrigger.shouldRun(screen))
    }

    @Test
    fun visibleCharCountIgnoresSecretFields() {
        val screen = snapshot(
            listOf(
                testNode(text = "账号", bounds = ScreenRect(0, 0, 100, 40)),
                testNode(
                    className = "android.widget.EditText",
                    text = "hunter2",
                    password = true,
                    editable = true,
                    bounds = ScreenRect(0, 50, 400, 120)
                )
            )
        )
        assertTrue(OcrTrigger.visibleCharCount(screen) < 10)
    }
}
