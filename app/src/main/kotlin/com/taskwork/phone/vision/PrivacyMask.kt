package com.taskwork.phone.vision

import com.taskwork.phone.actuator.SecretInputGuard
import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot

/**
 * Collects the screen areas that must be blacked out before any image can leave the device.
 *
 * A region is secret when a node is a password field, or an editable field whose hint/
 * id/text/description names a password, verification code or payment context. Only
 * editable nodes are considered, so ordinary labels such as "支付方式" are not masked.
 *
 * The pure geometry ([toImageRect]) is unit tested; painting happens in the Android layer.
 */
object PrivacyMask {

    /** Screen-space rectangles to mask, already merged where they overlap. */
    fun regionsOf(snapshot: ScreenSnapshot): List<ScreenRect> =
        mergeOverlapping(snapshot.flatNodes.filter(::isSensitiveNode).map { it.bounds })

    /**
     * A node is masked if it is a secret input *or* it displays credential text such as an
     * OTP code. The second case matters: a code shown in a TextView is not editable, but it
     * is still a credential and must never be uploaded in a screenshot.
     */
    fun isSensitiveNode(node: ScreenNode): Boolean =
        isSecretField(node) || SecretInputGuard.isSensitiveDisplay(
            viewId = node.viewId,
            hintText = node.hint,
            text = node.text,
            description = node.description
        )
    fun isSecretField(node: ScreenNode): Boolean {
        if (!node.editable) return node.password
        return SecretInputGuard.isSecret(
            isPassword = node.password,
            viewId = node.viewId,
            hintText = node.hint,
            text = node.text,
            description = node.description
        )
    }

    /**
     * Maps a screen-space rect into image-space pixels. A screenshot may differ in size from
     * the reported display (scaling, cutout, rotation), so factors are supplied separately.
     */
    fun toImageRect(rect: ScreenRect, scaleX: Float, scaleY: Float, imageWidth: Int, imageHeight: Int): ScreenRect {
        val left = (rect.left * scaleX).toInt().coerceIn(0, imageWidth)
        val top = (rect.top * scaleY).toInt().coerceIn(0, imageHeight)
        val right = (rect.right * scaleX).toInt().coerceIn(0, imageWidth)
        val bottom = (rect.bottom * scaleY).toInt().coerceIn(0, imageHeight)
        return ScreenRect(left, top, right, bottom)
    }

    /** Merges rectangles that overlap, so one label is not painted twice. */
    fun mergeOverlapping(rects: List<ScreenRect>): List<ScreenRect> {
        if (rects.size <= 1) return rects
        val merged = ArrayList<ScreenRect>()
        for (rect in rects) {
            if (rect.isEmpty) continue
            var current = rect
            var absorbed = true
            while (absorbed) {
                absorbed = false
                val it = merged.iterator()
                while (it.hasNext()) {
                    val other = it.next()
                    if (overlaps(current, other)) {
                        current = union(current, other)
                        it.remove()
                        absorbed = true
                    }
                }
            }
            merged.add(current)
        }
        return merged
    }

    private fun overlaps(a: ScreenRect, b: ScreenRect): Boolean {
        val i = a.intersect(b)
        return !i.isEmpty
    }

    private fun union(a: ScreenRect, b: ScreenRect): ScreenRect = ScreenRect(
        left = minOf(a.left, b.left),
        top = minOf(a.top, b.top),
        right = maxOf(a.right, b.right),
        bottom = maxOf(a.bottom, b.bottom)
    )
}
