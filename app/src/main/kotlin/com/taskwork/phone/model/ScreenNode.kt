package com.taskwork.phone.model

/**
 * Immutable, Android-free representation of one accessibility node.
 *
 * [ref] indexes the capture's native AccessibilityNodeInfo list (valid only while that
 * capture is held). [elementId] is the 1-based number shown to the model; 0 means the
 * node was not numbered (structural container without actionable content).
 */
data class ScreenNode(
    val ref: Int,
    val elementId: Int,
    val key: ElementKey,
    val children: List<ScreenNode>,
    val clickable: Boolean,
    val longClickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val selected: Boolean,
    val focused: Boolean,
    val enabled: Boolean,
    val password: Boolean,
    val heading: Boolean,
    val showingHint: Boolean,
    /** Bitmask of supported scroll directions, resolved from the node's action list. */
    val scrollDirections: Int,
    val supportedActions: Int
) {
    val bounds: ScreenRect get() = key.bounds
    val text: String? get() = key.text
    val description: String? get() = key.description
    val viewId: String? get() = key.viewId
    val className: String get() = key.className
    val roleHint: String? get() = key.roleHint
    val hint: String? get() = key.hint

    /** Whether this node is worth exposing as a numbered element to the model. */
    val isInteractive: Boolean
        get() = clickable || longClickable || editable || scrollable ||
            checkable || heading || !text.isNullOrBlank() ||
            !description.isNullOrBlank()

    /** True for password/secret editable fields, which must never be auto-filled. */
    val isSecretInput: Boolean
        get() = editable && password
}
