package com.taskwork.agent

import com.taskwork.phone.model.ScrollContainerPicker
import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenSnapshot

/**
 * Picks which scrollable container to use when a planned element disappeared from view.
 *
 * Pure logic so the choice can be tested without a device. The largest visible scrollable
 * node wins: it is almost always the page/list body, while small horizontal carousels would
 * scroll in the wrong direction.
 */
object ScrollRecovery {

    fun chooseContainer(snapshot: ScreenSnapshot): ScreenNode? =
        ScrollContainerPicker.chooseLargestPage(snapshot)
            ?: snapshot.flatNodes
                .asSequence()
                .filter { it.elementId > 0 && it.scrollable && it.enabled }
                .filter { node ->
                    !node.bounds.isEmpty &&
                        !node.bounds.intersect(snapshot.displayBounds).isEmpty
                }
                .maxByOrNull { node ->
                    val b = node.bounds
                    b.width.toLong() * b.height.toLong()
                }
}
