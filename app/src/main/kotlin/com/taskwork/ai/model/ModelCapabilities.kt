package com.taskwork.ai.model

/**
 * Static capability record for a model, mirroring the fields required by the
 * project specification (section 5.1).
 */
data class ModelCapabilities(
    val supportsVision: Boolean = false,
    val supportsToolCalling: Boolean = false,
    val supportsStructuredOutput: Boolean = false,
    val supportsStreaming: Boolean = false,
    val maxImageSize: Int? = null,
    val contextWindow: Int? = null
) {
    /** A model may only enter the visual control mode when it supports vision. */
    val canEnterVisualControl: Boolean
        get() = supportsVision
}
