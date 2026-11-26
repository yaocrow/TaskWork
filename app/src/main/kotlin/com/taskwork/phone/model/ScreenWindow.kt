package com.taskwork.phone.model

/**
 * Immutable representation of one accessibility window. [type] is the
 * AccessibilityWindowInfo type constant (APP / SYSTEM / INPUT_METHOD / ...).
 */
data class ScreenWindow(
    val windowId: Int,
    val type: Int,
    val packageName: String?,
    val title: String?,
    val layer: Int,
    val bounds: ScreenRect,
    val isActive: Boolean,
    val root: ScreenNode?
) {
    val isInputMethod: Boolean get() = type == TYPE_INPUT_METHOD

    companion object {
        // Mirrors AccessibilityWindowInfo.TYPE_INPUT_METHOD (kept as a constant so the
        // model stays Android-free).
        const val TYPE_INPUT_METHOD = 2
    }
}
