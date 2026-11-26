package com.taskwork.phone.ocr

import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.vision.PrivacyMask

/**
 * Decides when the on-device OCR pass earns its latency.
 *
 * OCR is only worth running when the accessibility tree does not already describe the
 * screen: image questions, canvas/WebView apps, icon-only toolbars, custom-drawn homework
 * pages. On a normal text-rich Android screen the tree is both faster and more accurate, so
 * running OCR there would only add 200-600ms to a step that the user already perceives as
 * slow.
 *
 * Pure function of the snapshot; covered by unit tests.
 */
object OcrTrigger {

    /** Below this many visible characters the tree cannot carry a question. */
    const val SPARSE_TEXT_CHARS = 60

    /** A large image plus this little text almost always means "the content is pixels". */
    const val IMAGE_WITH_TEXT_CHARS = 400

    /** Dense custom UI (many nodes, few words) usually renders its text on a canvas. */
    const val DENSE_UI_TEXT_CHARS = 220

    /**
     * A labelled list (Settings, a menu, a form) is already readable from the tree. OCR on
     * these screens usually returns one or two fragments that repeat the tree, while costing
     * 300-500 ms on the main observation path. Those screens are exactly the common case for
     * "open an app / change a setting" tasks, so this cheap signal is checked before the
     * denser-UI heuristic below.
     */
    const val LEGIBLE_TEXT_CHARS = 80
    const val MIN_LABELED_TEXT_NODES = 6

    private data class TextStats(val chars: Int, val labeledNodes: Int)

    private fun statsOf(visible: List<com.taskwork.phone.model.ScreenNode>): TextStats {
        var chars = 0
        var labeledNodes = 0
        for (node in visible) {
            if (PrivacyMask.isSensitiveNode(node)) continue
            val labelLength = (node.text?.length ?: 0) +
                (node.description?.length ?: 0) +
                (node.hint?.length ?: 0)
            if (labelLength > 0) labeledNodes++
            chars += labelLength
        }
        return TextStats(chars = chars, labeledNodes = labeledNodes)
    }

    /**
     * True when the accessibility tree already carries enough labels to plan a normal
     * text-driven step. A large image keeps this false: a worksheet or canvas may expose a
     * few surrounding labels while the content that actually matters is still pixels.
     */
    fun hasLegibleTree(snapshot: ScreenSnapshot): Boolean {
        val display = snapshot.displayBounds
        if (display.isEmpty) return false
        val visible = snapshot.flatNodes.filter { node ->
            !node.bounds.isEmpty && !node.bounds.intersect(display).isEmpty
        }
        if (visible.isEmpty()) return false
        val stats = statsOf(visible)
        return stats.labeledNodes >= MIN_LABELED_TEXT_NODES &&
            stats.chars >= LEGIBLE_TEXT_CHARS &&
            !hasLargeImage(visible, display)
    }

    fun shouldRun(snapshot: ScreenSnapshot): Boolean {
        val display = snapshot.displayBounds
        if (display.isEmpty) return false
        val visible = snapshot.flatNodes.filter { node ->
            !node.bounds.isEmpty && !node.bounds.intersect(display).isEmpty
        }
        if (visible.isEmpty()) return true

        val stats = statsOf(visible)
        if (stats.labeledNodes >= MIN_LABELED_TEXT_NODES &&
            stats.chars >= LEGIBLE_TEXT_CHARS &&
            !hasLargeImage(visible, display)
        ) {
            return false
        }
        if (stats.chars < SPARSE_TEXT_CHARS) return true
        if (stats.chars >= IMAGE_WITH_TEXT_CHARS) return false
        if (hasLargeImage(visible, display)) return true
        return visible.size > 25 && stats.chars < DENSE_UI_TEXT_CHARS
    }

    /** Visible, secret-free character count, used by the loop as a readability signal. */
    fun visibleCharCount(snapshot: ScreenSnapshot): Int {
        val display = snapshot.displayBounds
        var chars = 0
        for (node in snapshot.flatNodes) {
            if (node.bounds.isEmpty || node.bounds.intersect(display).isEmpty) continue
            if (PrivacyMask.isSensitiveNode(node)) continue
            chars += (node.text?.length ?: 0) +
                (node.description?.length ?: 0) +
                (node.hint?.length ?: 0)
        }
        return chars
    }

    /**
     * True when a picture widget covers a meaningful part of the screen. Covers the usual
     * homework-app patterns: an ImageView holding a photo of the exercise, a WebView showing
     * an image-based quiz, a SurfaceView playing a video frame.
     */
    fun hasLargeImage(nodes: List<com.taskwork.phone.model.ScreenNode>, display: com.taskwork.phone.model.ScreenRect): Boolean {
        if (display.area <= 0L) return false
        return nodes.any { node ->
            val name = node.className.substringAfterLast('.')
            val imageLike = name.contains("ImageView", ignoreCase = true) ||
                name.contains("SurfaceView", ignoreCase = true) ||
                name.contains("TextureView", ignoreCase = true) ||
                name.contains("VideoView", ignoreCase = true) ||
                name.contains("Canvas", ignoreCase = true) ||
                name.contains("WebView", ignoreCase = true)
            imageLike && node.bounds.area * 100 >= display.area * 8
        }
    }
}
