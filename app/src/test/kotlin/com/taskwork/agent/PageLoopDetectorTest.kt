package com.taskwork.agent

import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLoopDetectorTest {

    @Test
    fun `bouncing between two pages trips on the fourth return`() {
        val detector = PageLoopDetector()
        val pages = listOf("settings", "search", "settings", "search", "settings", "search")
        assertFalse(pages.any(detector::observe))
        assertTrue(detector.observe("settings"))
    }

    @Test
    fun `many actions on one screen are not treated as a loop`() {
        // Five switches on one settings page is legitimate work; the step budget bounds it
        // and the action-signature brake catches genuine repetition.
        val detector = PageLoopDetector()
        repeat(12) {
            assertFalse(detector.observe("display"))
        }
    }

    @Test
    fun `repeating a three-page cycle trips`() {
        val detector = PageLoopDetector()
        val pages = listOf(
            "home", "search", "display",
            "home", "search", "display",
            "home", "search", "display"
        )
        assertFalse(pages.any(detector::observe))
        assertTrue(detector.observe("home"))
    }

    @Test
    fun `three-page navigation does not count as a loop`() {
        val detector = PageLoopDetector()
        // Each round opens a different section, so the pages keep changing.
        val pages = listOf(
            "home", "search", "display",
            "home", "wifi", "display",
            "home", "battery", "display"
        )
        assertFalse(pages.any(detector::observe))
    }

    @Test
    fun `reset clears the window after recorded progress`() {
        val detector = PageLoopDetector()
        detector.observe("home")
        detector.observe("search")
        detector.observe("home")
        detector.observe("search")
        detector.observe("home")
        detector.reset()
        assertFalse(detector.observe("home"))
        assertFalse(detector.observe("search"))
        assertFalse(detector.observe("home"))
        assertFalse(detector.observe("search"))
    }

    @Test
    fun `blank fingerprints are rejected`() {
        val detector = PageLoopDetector()
        runCatching { detector.observe("  ") }.let { result ->
            assertTrue(result.isFailure)
        }
    }

    @Test
    fun `retyping a search query does not change the page fingerprint`() {
        // The settings search screen is one page; appending letters to the query box changes
        // only editable text, which must not count as a new page.
        fun searchScreen(query: String) = testSnapshot(
            nodes = listOf(
                testNode(
                    elementId = 1,
                    viewId = "com.android.settings.intelligence:id/search_view",
                    className = "android.widget.SearchView",
                    text = query,
                    editable = true,
                    clickable = true
                ),
                testNode(
                    elementId = 2,
                    viewId = "com.android.settings.intelligence:id/list",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    scrollable = true
                )
            ),
            foreground = "com.android.settings.intelligence"
        )

        assertEquals(PageFingerprint.of(searchScreen("温度")), PageFingerprint.of(searchScreen("温度CPU")))
        assertEquals(PageFingerprint.of(searchScreen("温度CPU")), PageFingerprint.of(searchScreen("temperature")))
    }

    @Test
    fun `retyping the same field on a static page trips the input brake`() {
        val detector = InputRewriteDetector()
        val page = "settings|search"
        assertFalse(detector.observe("search_src_text", page))
        assertFalse(detector.observe("search_src_text", page))
        assertFalse(detector.observe("search_src_text", page))
        assertTrue(detector.observe("search_src_text", page))
    }

    @Test
    fun `filling different fields one by one is not a loop`() {
        val detector = InputRewriteDetector()
        val page = "profile|edit"
        assertFalse(detector.observe("name", page))
        assertFalse(detector.observe("phone", page))
        assertFalse(detector.observe("address", page))
        assertFalse(detector.observe("city", page))
        assertFalse(detector.observe("zip", page))
    }

    @Test
    fun `a page reaction resets the rewrite count`() {
        val detector = InputRewriteDetector()
        assertFalse(detector.observe("query", "page|empty"))
        assertFalse(detector.observe("query", "page|empty"))
        assertFalse(detector.observe("query", "page|empty"))
        // The query returned results, so the page reacted: this is progress, not a spin.
        assertFalse(detector.observe("query", "page|results"))
        assertFalse(detector.observe("query", "page|results"))
    }

    @Test
    fun `content fingerprint ignores typed text but sees results`() {
        fun searchPage(query: String, result: String) = testSnapshot(
            nodes = listOf(
                testNode(
                    elementId = 1,
                    viewId = "android:id/search_src_text",
                    className = "android.widget.AutoCompleteTextView",
                    text = query,
                    editable = true,
                    clickable = true
                ),
                testNode(elementId = 2, className = "android.widget.TextView", text = result)
            ),
            foreground = "com.android.settings.intelligence"
        )
        assertEquals(
            ContentFingerprint.of(searchPage("温度", "没有结果")),
            ContentFingerprint.of(searchPage("temperature", "没有结果"))
        )
        assertNotEquals(
            ContentFingerprint.of(searchPage("温度", "没有结果")),
            ContentFingerprint.of(searchPage("温度", "电池温度"))
        )
    }

    @Test
    fun `different control structure is a different page`() {
        val home = testSnapshot(
            nodes = listOf(
                testNode(elementId = 1, viewId = "android:id/title", className = "android.widget.TextView", text = "设置"),
                testNode(elementId = 2, viewId = "android:id/list", className = "androidx.recyclerview.widget.RecyclerView", scrollable = true)
            ),
            foreground = "com.android.settings"
        )
        val display = testSnapshot(
            nodes = listOf(
                testNode(elementId = 1, viewId = "android:id/action_bar", className = "android.widget.Toolbar", clickable = true),
                testNode(elementId = 2, viewId = "android:id/switch_widget", className = "android.widget.Switch", clickable = true, checkable = true)
            ),
            foreground = "com.android.settings"
        )
        assertNotEquals(PageFingerprint.of(home), PageFingerprint.of(display))
    }
}
