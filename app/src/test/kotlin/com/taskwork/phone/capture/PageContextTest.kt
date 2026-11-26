package com.taskwork.phone.capture

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.model.ScreenWindow
import com.taskwork.phone.testNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageContextTest {

    private fun window(
        id: Int = 1,
        type: Int = 1,
        pkg: String? = "com.demo",
        title: String? = "Demo",
        active: Boolean = true
    ) = ScreenWindow(
        windowId = id,
        type = type,
        packageName = pkg,
        title = title,
        layer = 0,
        bounds = ScreenRect(0, 0, 1080, 1920),
        isActive = active,
        root = null
    )

    private fun snapshot(
        pkg: String? = "com.demo",
        windows: List<ScreenWindow> = listOf(window()),
        nodes: List<com.taskwork.phone.model.ScreenNode> = emptyList()
    ) = ScreenSnapshot(
        screenId = "s",
        generation = 1L,
        foregroundPackage = pkg,
        orientation = 0,
        displayBounds = ScreenRect(0, 0, 1080, 1920),
        windows = windows,
        flatNodes = nodes,
        truncated = false,
        nodeLimitReached = false,
        keyboardShown = false,
        capturedAtUptime = 0L
    )

    @Test
    fun inPlaceUpdateKeepsContext() {
        // Window id churn alone is not a page change.
        assertTrue(PageContext.unchanged(snapshot(), snapshot(windows = listOf(window(id = 9)))))
    }

    @Test
    fun appSwitchChangesContext() {
        assertFalse(
            PageContext.unchanged(
                snapshot(),
                snapshot(pkg = "com.other", windows = listOf(window(pkg = "com.other")))
            )
        )
    }

    @Test
    fun dialogChangesContext() {
        val base = snapshot()
        val withDialog = snapshot(
            windows = listOf(window(), window(id = 2, type = 3, title = "提示", active = true))
        )
        assertFalse(PageContext.unchanged(base, withDialog))
    }

    @Test
    fun activityTitleChangeChangesContext() {
        assertFalse(
            PageContext.unchanged(snapshot(), snapshot(windows = listOf(window(title = "结果页"))))
        )
    }

    @Test
    fun inPlaceCounterUpdateKeepsContext() {
        val before = snapshot(nodes = listOf(testNode(elementId = 1, text = "计数 1", clickable = true)))
        val after = snapshot(nodes = listOf(testNode(elementId = 1, text = "计数 2", clickable = true)))
        assertTrue(PageContext.unchanged(before, after))
    }

    @Test
    fun sameTitleLayoutChangeChangesContext() {
        val before = snapshot(nodes = listOf(testNode(elementId = 1, text = "按钮", clickable = true)))
        val after = snapshot(
            nodes = listOf(
                testNode(elementId = 1, text = "按钮", clickable = true),
                testNode(elementId = 2, text = "新页面按钮", clickable = true)
            )
        )
        assertFalse(PageContext.unchanged(before, after))
    }

    @Test
    fun nullSnapshotIsStable() {
        assertTrue(PageContext.unchanged(null, null))
        assertFalse(PageContext.unchanged(null, snapshot()))
    }

    @Test
    fun repeatPageIdentityIgnoresCounterTextImeAndBackgroundWindows() {
        val canvasRoot = testNode(
            className = "android.widget.FrameLayout",
            children = listOf(
                testNode(
                    className = "android.view.View",
                    children = listOf(testNode(className = "android.webkit.WebView"))
                )
            )
        )
        val canvas = window(title = "CanvasCounterActivity").copy(root = canvasRoot)
        val ime = window(id = 5, type = 2, pkg = "com.ime", title = "InputMethod", active = false)
        val background = window(id = 7, title = "DemoTargetActivity", active = false).copy(
            root = testNode(className = "androidx.compose.ui.platform.ComposeView")
        )
        val before = snapshot(
            windows = listOf(canvas, ime, background),
            nodes = listOf(testNode(elementId = 1, text = "Canvas 计数：1"))
        )
        val after = snapshot(
            windows = listOf(canvas.copy(windowId = 9), ime.copy(windowId = 6), background),
            nodes = listOf(testNode(elementId = 1, text = "Canvas 计数：2"))
        )
        assertTrue(PageContext.pageIdentity(before) == PageContext.pageIdentity(after))
    }

    @Test
    fun repeatPageIdentityUsesActiveWindowEvenWhenTitlesMatch() {
        val appTitle = "TaskWork 操控测试目标"
        val demo = window(title = appTitle).copy(
            root = testNode(className = "androidx.compose.ui.platform.ComposeView")
        )
        val canvas = window(title = appTitle).copy(
            root = testNode(className = "android.webkit.WebView")
        )
        assertFalse(
            PageContext.pageIdentity(snapshot(windows = listOf(demo))) ==
                PageContext.pageIdentity(snapshot(windows = listOf(canvas)))
        )
    }
}