package com.taskwork.phone

import com.taskwork.phone.model.ElementKey
import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenRect

/**
 * Test helper that builds immutable nodes with sensible defaults, mirroring only the
 * fields relevant to the pure-logic tests.
 */
internal fun testNode(
    ref: Int = 0,
    elementId: Int = 0,
    viewId: String? = null,
    className: String = "android.widget.Button",
    roleHint: String? = null,
    text: String? = null,
    description: String? = null,
    hint: String? = null,
    bounds: ScreenRect = ScreenRect(0, 0, 100, 100),
    depth: Int = 0,
    clickable: Boolean = false,
    longClickable: Boolean = false,
    editable: Boolean = false,
    scrollable: Boolean = false,
    checkable: Boolean = false,
    checked: Boolean = false,
    showingHint: Boolean = false,
    password: Boolean = false,
    children: List<ScreenNode> = emptyList()
): ScreenNode {
    val key = ElementKey(
        viewId = viewId,
        className = className,
        roleHint = roleHint,
        text = text,
        description = description,
        hint = hint,
        bounds = bounds,
        depth = depth
    )
    return ScreenNode(
        ref = ref,
        elementId = elementId,
        key = key,
        children = children,
        clickable = clickable,
        longClickable = longClickable,
        editable = editable,
        scrollable = scrollable,
        checkable = checkable,
        checked = checked,
        selected = false,
        focused = false,
        enabled = true,
        password = password,
        heading = false,
        showingHint = showingHint,
        scrollDirections = 0,
        supportedActions = 0
    )
}
