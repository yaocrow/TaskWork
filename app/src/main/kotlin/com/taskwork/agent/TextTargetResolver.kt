package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import kotlin.math.abs

/**
 * Resolves a visible label to a tap point without knowing the app.
 *
 * Why this exists: a lot of real screens (WebView result pages, Flutter lists, mini-programs)
 * expose the text the user sees but not a clickable node with a useful element id. Asking the
 * model to guess a pixel coordinate from a screenshot is unreliable and app-specific. The
 * resolver uses two generic sources in order:
 *
 * 1. the accessibility tree;
 * 2. local OCR lines, which already carry screen coordinates.
 *
 * Editable regions (search boxes) are excluded. Otherwise the query text in the search box
 * would win over the result row carrying the same text, and the model would keep tapping the
 * box it just filled. Matching nodes inside an input are treated as the input, not as a new
 * target.
 */
object TextTargetResolver {

    data class Target(
        val x: Int,
        val y: Int,
        val label: String,
        val source: String,
        val clickable: Boolean,
        /** Numbered clickable row/container around the label, or 0 when none was found. */
        val elementId: Int = 0
    )

    private data class Candidate(
        val target: Target,
        val top: Int,
        val left: Int,
        val area: Long
    )

    /**
     * @param query visible text to find; case-insensitive contains match by default.
     * @param index 1-based occurrence among the ranked candidates. Defaults to the first.
     * @param exact require the whole label to equal [query] after trim.
     */
    fun resolve(
        observation: AgentObservation,
        query: String,
        index: Int = 1,
        exact: Boolean = false,
        /**
         * When the label the model wants is the same text the task asked to search, a WebView
         * or custom search page often shows that text twice: once in the top search bar and
         * once in the actual result row. Tapping the search bar again never opens the result.
         * With this flag the resolver drops top-chrome candidates when a lower candidate
         * exists, without knowing the app or its package.
         */
        preferResultsOverTopBar: Boolean = false
    ): Target? {
        val needle = query.trim()
        if (needle.isEmpty()) return null
        val snapshot = observation.snapshot
        val display = snapshot.displayBounds
        val editableBounds = snapshot.flatNodes
            .filter { node ->
                (node.editable || node.isSecretInput) &&
                    !node.bounds.isEmpty &&
                    !node.bounds.intersect(display).isEmpty
            }
            .map { it.bounds }

        val candidates = ArrayList<Candidate>()

        snapshot.flatNodes.forEach { node ->
            if (node.bounds.isEmpty || node.bounds.intersect(display).isEmpty) return@forEach
            if (node.editable || node.isSecretInput) return@forEach
            val label = nodeLabel(node) ?: return@forEach
            if (!matches(label, needle, exact)) return@forEach
            if (isInsideEditable(node.bounds, editableBounds)) return@forEach
            val anchor = findClickableAnchor(
                snapshot = snapshot,
                display = display,
                centerX = node.bounds.centerX,
                centerY = node.bounds.centerY,
                labelArea = node.bounds.area
            )
            candidates += Candidate(
                target = Target(
                    x = anchor?.bounds?.centerX ?: node.bounds.centerX,
                    y = anchor?.bounds?.centerY ?: node.bounds.centerY,
                    label = label,
                    source = "tree",
                    clickable = anchor != null || node.clickable || node.longClickable,
                    elementId = anchor?.elementId ?: 0
                ),
                top = node.bounds.top,
                left = node.bounds.left,
                area = node.bounds.area
            )
        }

        observation.ocr?.takeIf { it.ok }?.lines?.forEach { line ->
            if (line.uncertain || line.confidence < MIN_OCR_CONFIDENCE) return@forEach
            if (line.bounds.isEmpty || line.bounds.intersect(display).isEmpty) return@forEach
            if (!matches(line.text, needle, exact)) return@forEach
            if (isInsideEditable(line.bounds, editableBounds)) return@forEach
            // The same label already has a precise tree candidate at the same place; do not
            // offer a second duplicate target that the model would count as another result.
            if (candidates.any { near(it.target, line.bounds) && sameLabel(it.target.label, line.text) }) {
                return@forEach
            }
            candidates += Candidate(
                target = run {
                    val anchor = findClickableAnchor(
                        snapshot = snapshot,
                        display = display,
                        centerX = line.bounds.centerX,
                        centerY = line.bounds.centerY,
                        labelArea = line.bounds.area
                    )
                    Target(
                        x = anchor?.bounds?.centerX ?: line.bounds.centerX,
                        y = anchor?.bounds?.centerY ?: line.bounds.centerY,
                        label = line.text.trim(),
                        source = "ocr",
                        clickable = true,
                        elementId = anchor?.elementId ?: 0
                    )
                },
                top = line.bounds.top,
                left = line.bounds.left,
                area = line.bounds.area
            )
        }

        // Prefer a truly clickable node, then reading order. A non-clickable TextView inside
        // a clickable row still works for a coordinate tap; the row handles the touch.
        val ranked = candidates
            .sortedWith(
                compareByDescending<Candidate> { it.target.clickable }
                    .thenBy { it.top }
                    .thenBy { it.left }
                    .thenBy { it.area }
            )
            .distinctBy { "${normalize(it.target.label)}@${it.target.x / 8},${it.target.y / 8}" }

        val usable = if (preferResultsOverTopBar) {
            val topCutoff = display.top + (display.height * TOP_CHROME_BAND).toInt()
            val belowChrome = ranked.filter { it.top > topCutoff }
            if (belowChrome.isNotEmpty()) belowChrome else ranked
        } else {
            ranked
        }

        return usable.getOrNull(index - 1)?.target
    }

    /**
     * Finds the smallest numbered clickable container around a label. Text inside a row is
     * often a non-clickable TextView; using the row's ACTION_CLICK avoids a raw coordinate
     * tap that some system list/grid controls do not accept.
     */
    private fun findClickableAnchor(
        snapshot: com.taskwork.phone.model.ScreenSnapshot,
        display: ScreenRect,
        centerX: Int,
        centerY: Int,
        labelArea: Long
    ): com.taskwork.phone.model.ScreenNode? {
        val maxArea = minOf(
            display.area / 2,
            if (labelArea > 0) labelArea * MAX_ANCHOR_AREA_RATIO else Long.MAX_VALUE
        )
        return snapshot.flatNodes.asSequence()
            .filter { node ->
                node.elementId > 0 &&
                    node.clickable &&
                    !node.editable &&
                    !node.bounds.isEmpty &&
                    node.bounds.contains(centerX, centerY) &&
                    node.bounds.area <= maxArea
            }
            .minByOrNull { it.bounds.area }
    }

    /** True when a label is only visible inside an input and must not be treated as a target. */
    private fun isInsideEditable(bounds: ScreenRect, editableBounds: List<ScreenRect>): Boolean {
        if (editableBounds.isEmpty()) return false
        val centerY = bounds.centerY
        val centerX = bounds.centerX
        return editableBounds.any { editable ->
            editable.contains(centerX, centerY) || editable.overlapRatio(bounds) >= EDITABLE_OVERLAP
        }
    }

    private fun near(target: Target, bounds: ScreenRect): Boolean =
        abs(target.x - bounds.centerX) <= DEDUPE_DISTANCE &&
            abs(target.y - bounds.centerY) <= DEDUPE_DISTANCE

    private fun sameLabel(a: String, b: String): Boolean =
        normalize(a) == normalize(b)

    private fun matches(label: String, needle: String, exact: Boolean): Boolean {
        val normalizedLabel = normalize(label)
        val normalizedNeedle = normalize(needle)
        if (normalizedNeedle.isEmpty()) return false
        return if (exact) normalizedLabel == normalizedNeedle
        else normalizedLabel.contains(normalizedNeedle)
    }

    private fun normalize(value: String): String =
        value.replace('\n', ' ')
            .replace('\r', ' ')
            .replace(Regex("\\s+"), "")
            .trim()
            .lowercase()

    private fun nodeLabel(node: com.taskwork.phone.model.ScreenNode): String? =
        listOfNotNull(node.text, node.description, node.hint)
            .firstOrNull { it.isNotBlank() }
            ?.replace('\n', ' ')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private const val MIN_OCR_CONFIDENCE = 0.45f
    private const val EDITABLE_OVERLAP = 0.35
    private const val DEDUPE_DISTANCE = 24
    private const val TOP_CHROME_BAND = 0.12
    private const val MAX_ANCHOR_AREA_RATIO = 40L
}
