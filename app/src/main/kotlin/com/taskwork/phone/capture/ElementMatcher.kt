package com.taskwork.phone.capture

import com.taskwork.phone.model.ElementKey
import com.taskwork.phone.model.ScreenNode
import kotlin.math.abs

/**
 * Best-match resolver used to re-locate an element in a fresh capture.
 *
 * Ranking rather than fingerprint equality means a harmless re-render (small bounds
 * shift, list recycling) still resolves, while a genuinely different element scores
 * below [MIN_SCORE] and is refused.
 */
object ElementMatcher {

    data class Match(val node: ScreenNode, val score: Int)

    private const val BOUNDS_GRID = 20

    fun findBest(target: ElementKey, candidates: List<ScreenNode>): Match? {
        var bestNode: ScreenNode? = null
        var bestScore = 0
        for (candidate in candidates) {
            val score = score(target, candidate)
            if (score > bestScore) {
                bestScore = score
                bestNode = candidate
            }
        }
        val node = bestNode ?: return null
        return if (bestScore >= MIN_SCORE) Match(node, bestScore) else null
    }

    private fun score(target: ElementKey, candidate: ScreenNode): Int {
        val ck = candidate.key
        var score = 0

        // Resource-id is the strongest stable identifier.
        if (!target.viewId.isNullOrBlank()) {
            score += if (target.viewId == ck.viewId) SCORE_VIEW_ID else PENALTY_VIEW_ID
        }
        if (!target.text.isNullOrBlank()) {
            score += if (target.text == ck.text) SCORE_TEXT else PENALTY_TEXT
        }
        if (!target.description.isNullOrBlank()) {
            score += if (target.description == ck.description) SCORE_DESC else PENALTY_DESC
        }
        score += if (target.className == ck.className) SCORE_CLASS else PENALTY_CLASS
        if (target.roleHint != null && target.roleHint == ck.roleHint) score += SCORE_ROLE

        // Bounds: exact quantised match scores high; otherwise a partial score for close centres.
        val qt = target.bounds.quantized(BOUNDS_GRID)
        val qc = ck.bounds.quantized(BOUNDS_GRID)
        score += if (qt == qc) {
            SCORE_BOUNDS
        } else {
            val dx = abs(qt.centerX - qc.centerX)
            val dy = abs(qt.centerY - qc.centerY)
            val distance = dx + dy
            when {
                distance <= BOUNDS_GRID -> 20
                distance <= BOUNDS_GRID * 4 -> 10
                else -> 0
            }
        }

        if (target.depth == ck.depth) score += SCORE_DEPTH
        return score
    }

    private const val SCORE_VIEW_ID = 100
    private const val PENALTY_VIEW_ID = -60
    private const val SCORE_TEXT = 60
    private const val PENALTY_TEXT = -50
    private const val SCORE_DESC = 50
    private const val PENALTY_DESC = -40
    private const val SCORE_CLASS = 20
    private const val PENALTY_CLASS = -10
    private const val SCORE_ROLE = 15
    private const val SCORE_BOUNDS = 40
    private const val SCORE_DEPTH = 5
    private const val MIN_SCORE = 50
}
