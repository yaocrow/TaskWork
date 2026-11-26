package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot

/** Builds an Android-free snapshot for agent tests. */
internal fun testSnapshot(
    nodes: List<com.taskwork.phone.model.ScreenNode>,
    foreground: String? = "com.demo",
    bounds: ScreenRect = ScreenRect(0, 0, 1080, 1920),
    generation: Long = 1L
): ScreenSnapshot = ScreenSnapshot(
    screenId = "screen-$generation",
    generation = generation,
    foregroundPackage = foreground,
    orientation = 0,
    displayBounds = bounds,
    windows = emptyList(),
    flatNodes = nodes,
    truncated = false,
    nodeLimitReached = false,
    keyboardShown = false,
    capturedAtUptime = 0L
)

internal fun testObservation(
    nodes: List<com.taskwork.phone.model.ScreenNode>,
    imageBase64: String? = null,
    generation: Long = 1L,
    foreground: String = "com.demo"
): AgentObservation {
    val snap = testSnapshot(nodes, foreground = foreground, generation = generation)
    return AgentObservation(
        generation = generation,
        foregroundPackage = snap.foregroundPackage,
        snapshot = snap,
        imageBase64 = imageBase64,
        secureWindow = false,
        hasVision = imageBase64 != null
    )
}
