package com.taskwork.phone

import com.taskwork.phone.model.ScreenNode
import com.taskwork.safety.RiskTarget

/** Bridges the screen model to the Android-free risk rules. */
fun ScreenNode.toRiskTarget(): RiskTarget = RiskTarget(
    text = text,
    description = description,
    hint = hint,
    viewId = viewId,
    className = className,
    password = password,
    editable = editable
)
