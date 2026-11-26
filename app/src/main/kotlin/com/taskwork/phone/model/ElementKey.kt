package com.taskwork.phone.model

/**
 * Robust identity of a node, used to re-locate the same element in a fresh capture.
 *
 * Unlike a single fingerprint string, the individual components let the matcher rank
 * candidates by best match (resource-id first, then text/description, then bounds) so
 * harmless re-renders do not force a "screen expired" failure.
 */
data class ElementKey(
    val viewId: String?,
    val className: String,
    val roleHint: String?,
    val text: String?,
    val description: String?,
    /** Input hint (placeholder) text; needed to classify secret fields before masking. */
    val hint: String?,
    val bounds: ScreenRect,
    val depth: Int
) {
    /** Stable short hash used for exact-equality checks and the content signature. */
    fun fingerprint(): Int {
        var result = 17
        result = 31 * result + (viewId?.hashCode() ?: 0)
        result = 31 * result + className.hashCode()
        result = 31 * result + (roleHint?.hashCode() ?: 0)
        result = 31 * result + (text?.hashCode() ?: 0)
        result = 31 * result + (description?.hashCode() ?: 0)
        result = 31 * result + (hint?.hashCode() ?: 0)
        result = 31 * result + bounds.hashCode()
        return result
    }
}
