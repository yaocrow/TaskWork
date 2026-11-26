package com.taskwork.phone.capture

import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.model.ScreenNode

/**
 * Lightweight 64-bit hash of the *actionable* structure (packages, windows, numbered
 * elements and their quantised bounds). Used to detect when the UI has actually settled.
 *
 * Pure animation/progress events that do not change text, role or coarse bounds leave the
 * signature unchanged, so they cannot keep resetting the stability wait.
 */
object ContentSignature {

    private const val BOUNDS_GRID = 20
    private const val FNV_OFFSET = -3750763034362895579L // 14695981039346656037 unsigned
    private const val FNV_PRIME = 1099511628211L

    fun of(snapshot: ScreenSnapshot): Long {
        var hash = FNV_OFFSET
        hash = update(hash, snapshot.foregroundPackage)
        hash = update(hash, snapshot.windows.size)
        hash = update(hash, snapshot.keyboardShown)
        for (node in snapshot.elements) {
            hash = update(hash, node.key.fingerprint())
            hash = update(hash, node.bounds.quantized(BOUNDS_GRID).toString())
        }
        return hash
    }

    private fun update(hashIn: Long, value: String?): Long {
        var hash = hashIn
        if (value != null) {
            for (ch in value) {
                hash = hash xor ch.code.toLong()
                hash *= FNV_PRIME
            }
        }
        hash = hash xor 0L
        hash *= FNV_PRIME
        return hash
    }

    private fun update(hashIn: Long, value: Int): Long {
        var hash = hashIn
        var v = value
        repeat(4) {
            hash = hash xor (v and 0xFF).toLong()
            hash *= FNV_PRIME
            v = v shr 8
        }
        return hash
    }

    private fun update(hashIn: Long, value: Boolean): Long = update(hashIn, if (value) 1 else 0)

    @Suppress("unused")
    private fun nodeFingerprint(node: ScreenNode): Int = node.key.fingerprint()
}
