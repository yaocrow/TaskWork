package com.taskwork.phone.model

/**
 * Picks the container a vertical `scroll` should really move.
 *
 * Homework and reader pages often nest a page-sized WebView/ScrollView inside a small
 * scrollable card. The planner may name the card, and a node-level ACTION_SCROLL_FORWARD on
 * that card then moves only a few dozen pixels: the next question peeks in at the bottom.
 * The page body is the surface the user expects to move, so a vertical scroll that names a
 * narrow/short inner container is redirected to the largest page-sized vertical scroller
 * that contains it.
 *
 * Pure logic, Android-free, so the choice is unit-tested without a device.
 */
object ScrollContainerPicker {

    /** A page body must occupy at least this much of the display height. */
    const val PAGE_HEIGHT_RATIO = 0.45f

    /** ...and at least this much of its width. Excludes side rails and carousels. */
    const val PAGE_WIDTH_RATIO = 0.50f

    /** A target this wide is a page surface even when it is short (e.g. a one-question WebView). */
    private const val WIDE_TARGET_RATIO = 0.75f

    private const val VERTICAL_ACTIONS =
        ScrollDirection.DOWN or ScrollDirection.UP or
            ScrollDirection.FORWARD or ScrollDirection.BACKWARD

    fun choosePage(
        snapshot: ScreenSnapshot,
        target: ScreenNode,
        direction: Int
    ): ScreenNode? {
        if (!isVertical(direction)) return null
        val display = snapshot.displayBounds
        if (display.isEmpty || target.bounds.isEmpty) return null
        if (isPageSized(target.bounds, display)) return target
        // A narrow inner list should keep scrolling itself. Only lift a wide, short scroller
        // (the usual WebView/question card) onto the surrounding page body.
        if (target.bounds.width < display.width * WIDE_TARGET_RATIO) return null

        return pageCandidates(snapshot)
            .filter { it.bounds.contains(target.bounds.centerX, target.bounds.centerY) }
            .maxByOrNull { it.bounds.area }
    }

    /** Largest visible vertical page body, used when recovering a target that left the view. */
    fun chooseLargestPage(snapshot: ScreenSnapshot): ScreenNode? =
        pageCandidates(snapshot).maxByOrNull { it.bounds.area }

    private fun pageCandidates(snapshot: ScreenSnapshot): List<ScreenNode> {
        val display = snapshot.displayBounds
        if (display.isEmpty) return emptyList()
        return snapshot.flatNodes
            .asSequence()
            .filter { it.elementId > 0 && it.scrollable && it.enabled }
            .filter { !it.bounds.isEmpty && !it.bounds.intersect(display).isEmpty }
            .filter { isPageSized(it.bounds, display) }
            .filter { supportsVertical(it) }
            .toList()
    }

    fun isPageSized(bounds: ScreenRect, display: ScreenRect): Boolean =
        !bounds.isEmpty && !display.isEmpty &&
            bounds.height >= display.height * PAGE_HEIGHT_RATIO &&
            bounds.width >= display.width * PAGE_WIDTH_RATIO

    private fun supportsVertical(node: ScreenNode): Boolean =
        node.scrollDirections == 0 ||
            node.scrollDirections and VERTICAL_ACTIONS != 0

    private fun isVertical(direction: Int): Boolean =
        direction == ScrollDirection.DOWN || direction == ScrollDirection.UP ||
            direction == ScrollDirection.FORWARD || direction == ScrollDirection.BACKWARD
}