package com.taskwork.phone.model

/**
 * Immutable point-in-time view of the screen. The model may only reference elements from
 * the latest snapshot; [generation] is the safety gate that marks older snapshots stale.
 */
data class ScreenSnapshot(
    val screenId: String,
    val generation: Long,
    val foregroundPackage: String?,
    val orientation: Int,
    val displayBounds: ScreenRect,
    val windows: List<ScreenWindow>,
    val flatNodes: List<ScreenNode>,
    val truncated: Boolean,
    val nodeLimitReached: Boolean,
    val keyboardShown: Boolean,
    val capturedAtUptime: Long
) {
    /** Numbered elements in on-screen order. Built once: prompt building and fingerprinting
     * both read this list several times per step. */
    val elements: List<ScreenNode> = flatNodes.filter { it.elementId > 0 }

    fun element(elementId: Int): ScreenNode? =
        flatNodes.firstOrNull { it.elementId == elementId }

    val hasSecretInput: Boolean = flatNodes.any { it.isSecretInput }
}
