package com.taskwork.agent

import com.taskwork.phone.model.ScreenSnapshot

/**
 * Detects a run that keeps bouncing between a few screens without making progress.
 *
 * The action-signature brake only catches an identical reply. A model that alternates
 * "open search", "press back", "tap search" produces a different signature every step
 * while the page never moves forward, so that brake never fires and the run burns the
 * whole step budget. This guard looks at the observed pages instead.
 *
 * It is deliberately narrow: it only trips when the run *returns* to a page it already
 * left (so at least two distinct pages alternate) and that page has been seen
 * [maxHits] times inside the last [window] observations. A legitimate multi-control
 * page (five switches on one settings screen) never alternates, so it is left alone and
 * stays bounded by the step budget. Recorded progress resets the window.
 */
class PageLoopDetector(
    private val window: Int = DEFAULT_WINDOW,
    private val maxHits: Int = DEFAULT_MAX_HITS,
    private val maxDistinctPages: Int = DEFAULT_MAX_DISTINCT_PAGES
) {
    private val recent = ArrayDeque<String>()

    /**
     * Records the current page and returns true when the run is bouncing.
     * The caller resets the detector whenever real progress is recorded.
     */
    fun observe(fingerprint: String): Boolean {
        require(fingerprint.isNotBlank()) { "page fingerprint must not be blank" }
        recent.addLast(fingerprint)
        while (recent.size > window) recent.removeFirst()
        val hits = recent.count { it == fingerprint }
        val distinct = recent.distinct().size
        // distinct in 2..3 means the newest page was left and came back, while the run is
        // still confined to at most three screens. That is a loop, not a long but legitimate
        // sequence of actions on one screen. A task that keeps opening new sections grows
        // the distinct count and is left to the step budget.
        return distinct in 2..maxDistinctPages && hits >= maxHits
    }

    /** Clears the window after a ledger write or another confirmed sign of progress. */
    fun reset() {
        recent.clear()
    }

    val size: Int get() = recent.size

    companion object {
        const val DEFAULT_WINDOW = 10
        const val DEFAULT_MAX_HITS = 4
        const val DEFAULT_MAX_DISTINCT_PAGES = 3
    }
}

/** Stable page identity used only for local no-progress detection. */
object PageFingerprint {
    /**
     * Uses the page's *structure* rather than its text: package, active window title, element
     * count and the class/view-id/affordance signature of the numbered controls.
     *
     * Text is deliberately excluded. A search screen where the model keeps retyping a query
     * would otherwise produce a new fingerprint on every keystroke, which is exactly the
     * spin this guard must catch. Structural identity stays stable across those retries while
     * still separating the settings home from its sub-pages.
     */
    fun of(snapshot: ScreenSnapshot): String {
        val title = snapshot.windows
            .firstOrNull { it.isActive && !it.isInputMethod }
            ?.title
            ?: snapshot.windows.firstOrNull { !it.isInputMethod }?.title
            ?: ""
        val structure = snapshot.elements.asSequence()
            .take(MAX_STRUCTURE_NODES)
            .joinToString("\u001f") { node ->
                buildString {
                    append(node.className)
                    append(':').append(node.viewId.orEmpty().take(MAX_ID_CHARS))
                    append(':').append(if (node.clickable) 'c' else '-')
                    append(':').append(if (node.editable) 'e' else '-')
                    append(':').append(if (node.scrollable) 's' else '-')
                }
            }
        return buildString {
            append(snapshot.foregroundPackage.orEmpty())
            append('|').append(title.trim().take(MAX_TITLE_CHARS))
            append('|').append(snapshot.elements.size)
            append('|').append(structure.hashCode())
        }
    }

    private const val MAX_STRUCTURE_NODES = 32
    private const val MAX_ID_CHARS = 64
    private const val MAX_TITLE_CHARS = 64
}

/**
 * Content identity of a page: everything a user could notice changing *except* the values
 * they type into fields.
 *
 * Used together with [InputRewriteDetector]. Editable values are excluded on purpose, so
 * retyping the same box does not look like progress; labels, results, checked state and
 * the set of on-screen elements are included, so a real page reaction does.
 */
object ContentFingerprint {
    fun of(snapshot: ScreenSnapshot): String {
        val title = snapshot.windows
            .firstOrNull { it.isActive && !it.isInputMethod }
            ?.title
            ?: snapshot.windows.firstOrNull { !it.isInputMethod }?.title
            ?: ""
        val content = snapshot.flatNodes.asSequence()
            .filterNot { it.editable }
            .flatMap { node ->
                sequenceOf(
                    node.text, node.description,
                    if (node.checked) "\u0001checked" else null,
                    if (node.enabled) null else "\u0001disabled"
                )
            }
            .filterNotNull()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_CONTENT_LABELS)
            .joinToString("\u001f") { it.take(MAX_CONTENT_CHARS) }
        return buildString {
            append(snapshot.foregroundPackage.orEmpty())
            append('|').append(title.trim().take(MAX_CONTENT_TITLE_CHARS))
            append('|').append(snapshot.elements.size)
            append('|').append(content.hashCode())
        }
    }

    private const val MAX_CONTENT_LABELS = 48
    private const val MAX_CONTENT_CHARS = 80
    private const val MAX_CONTENT_TITLE_CHARS = 64
}

/**
 * Detects a model that keeps rewriting the *same* input field while the page never produces
 * anything it has not already shown.
 *
 * Observed on device: asked for an unavailable value, the model typed 温度 → 温度CPU →
 * 温度CPUCPU → temperature into the Settings search box, clearing it in between. Every step
 * had a new action signature, so the repeat brake missed; the field itself is not part of
 * [PageFingerprint] or [ContentFingerprint], so the page brakes missed too.
 *
 * Counting consecutive rewrites alone is not enough: clearing the box between attempts
 * toggles the page between two states that were both already seen. The guard therefore
 * remembers the content states this run has seen. Rewriting the same field while nothing
 * new appears counts as a retry; a state the page has never shown before counts as real
 * progress and restarts the count. `reset()` handles confirmed progress such as a ledger
 * write, a finish or a passive wait.
 */
class InputRewriteDetector(
    private val maxRewrites: Int = DEFAULT_MAX_REWRITES,
    private val maxRememberedStates: Int = MAX_REMEMBERED_STATES
) {
    private var lastTargetKey: String? = null
    private val seenStates = ArrayDeque<String>()
    private var rewrites = 0

    /** Returns true once the same field has been rewritten too many times without new content. */
    fun observe(targetKey: String, contentSignature: String): Boolean {
        val knownState = seenStates.contains(contentSignature)
        rewrites = if (targetKey == lastTargetKey && knownState) rewrites + 1 else 1
        lastTargetKey = targetKey
        if (!knownState) {
            seenStates.addLast(contentSignature)
            while (seenStates.size > maxRememberedStates) seenStates.removeFirst()
        }
        return rewrites >= maxRewrites
    }

    /** Clears the history after a confirmed sign of progress (ledger write, finish, passive wait). */
    fun reset() {
        lastTargetKey = null
        seenStates.clear()
        rewrites = 0
    }

    companion object {
        const val DEFAULT_MAX_REWRITES = 4
        const val MAX_REMEMBERED_STATES = 12
    }
}
