package com.taskwork.phone

import com.taskwork.phone.model.ElementKey

/**
 * Final guard against a model repeating the same click when the page did not visibly update.
 *
 * A click may succeed at the handler level while the accessibility tree remains on its pre-click
 * text. The next prompt then still shows the old label, and a model asked to "click once" can
 * click the same control again. This guard only arms after such an unchanged click, so a
 * genuinely state-changing control (toggles, counters that do refresh) is never throttled.
 */
class ClickRepeatGuard(private val windowMs: Long = DEFAULT_WINDOW_MS) {

    data class Site(
        val packageName: String?,
        val viewId: String?,
        val className: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    private var lastSite: Site? = null
    private var lastAtMs: Long = 0L

    /**
     * The guard protects tasks that do not ask for a repeat. For an explicit repeat request it
     * cannot be turned off completely, or a click beyond the requested count would become legal.
     * Instead the guard counts accepted clicks for this task and suppresses anything beyond the
     * user's number (e.g. two for "两次", three for "3 次").
     */
    private var repeatLimit = 1
    private var repeatClickCount = 0

    /**
     * The first site of the explicit-repeat task, kept for diagnostics. The limit itself is not
     * tied to this geometry: the model may address the same moving/list target through a slightly
     * different center point on the next turn, and a pure coordinate identity would reset the
     * budget and allow a third click.
     */
    private var repeatFirstSite: Site? = null

    /**
     * Page context where the explicit-repeat budget started. A navigation click before the
     * target must not consume that budget on the target page.
     */
    private var repeatPageContext: String? = null

    /**
     * The first clicked target's visible label. The explicit budget belongs to that target only:
     * a following click on another visible control (for example "打开详情页") is a normal next
     * step, not a third click of the repeated target.
     */
    private var repeatFirstLabel: String? = null

    val currentRepeatLimit: Int get() = repeatLimit
    val currentRepeatCount: Int get() = repeatClickCount

    /** True once the user-requested click count has actually succeeded. */
    val isRepeatBudgetSpent: Boolean
        get() = repeatLimit > 1 && repeatClickCount >= repeatLimit

    /** Compact diagnostic showing why a following click is no longer within the task budget. */
    fun repeatDebugState(): String {
        val first = repeatFirstSite?.let { "${it.left},${it.top}" } ?: "none"
        val firstLabel = repeatFirstLabel ?: "none"
        return "count=$repeatClickCount limit=$repeatLimit first_site=$first first_label=$firstLabel"
    }

    /**
     * Apply the current task's explicit-repeat intent and discard any site from the previous run.
     * The guard stays enabled in both modes; the limit decides whether the second click is legal.
     */
    fun resetForTask(task: String): Boolean {
        repeatLimit = TaskClickIntent.requestedRepeatClicks(task).coerceAtLeast(1)
        repeatClickCount = 0
        repeatFirstSite = null
        clear()
        return true
    }

    /**
     * Record a successful click. Only clicks on the armed repeat target consume the explicit
     * budget; a different control on the same page is a normal next step and must not be
     * mistaken for a third click of the target.
     */
    fun noteClick(
        site: Site,
        nowMs: Long,
        pageContext: String? = null,
        label: String? = null
    ) {
        if (repeatLimit <= 1) return
        val normalized = normalizeLabel(label)
        if (repeatClickCount == 0) {
            repeatFirstSite = site
            repeatFirstLabel = normalized
            repeatPageContext = pageContext
            repeatClickCount = 1
        } else if (isSameRepeatTarget(site, normalized)) {
            repeatClickCount++
        }
        lastSite = site
        lastAtMs = nowMs
    }

    /** True when the current click is still the target whose count the user specified. */
    fun isRepeatTarget(site: Site, label: String? = null): Boolean =
        repeatLimit > 1 && repeatClickCount > 0 && isSameRepeatTarget(site, normalizeLabel(label))

    /**
     * True when the first accepted click was on a different page than the page about to be
     * clicked. The navigation click that opens the target page is not part of the user's
     * explicit repeat budget.
     */
    fun pageChangedSinceArmed(pageContext: String?): Boolean =
        repeatClickCount > 0 &&
            pageContext != null &&
            repeatPageContext != null &&
            pageContext != repeatPageContext

    /**
     * True only when [site] is exactly the target whose last click was followed by an unchanged
     * tree, and that click happened within the guard window. A different target or an expired
     * entry clears the guard, so it cannot block unrelated future work.
     *
     * For an explicit repeat task the task-level success count is authoritative: after the user's
     * requested number of clicks has succeeded, any further click is refused even if its
     * coordinates differ. This is deliberately not a quick-double-click time window; verification
     * between the last requested click and a stray extra attempt can take longer than 10 seconds.
     * A page change starts a fresh budget, so the click that navigates to the target page cannot
     * consume the target page's repeats.
     */
    fun shouldSuppress(
        site: Site,
        nowMs: Long,
        pageContext: String? = null,
        label: String? = null
    ): Boolean {
        if (repeatLimit > 1) {
            if (pageChangedSinceArmed(pageContext)) {
                clear()
                return false
            }
            return repeatClickCount >= repeatLimit &&
                isSameRepeatTarget(site, normalizeLabel(label))
        }

        val previous = lastSite ?: return false
        val elapsed = nowMs - lastAtMs
        if (previous == site && elapsed in 0..windowMs) return true
        clear()
        return false
    }

    /** Arms the guard after a click succeeded but the post-click content signature was unchanged. */
    fun rememberUnchanged(site: Site, nowMs: Long) {
        if (repeatLimit > 1) return
        lastSite = site
        lastAtMs = nowMs
    }

    fun clear() {
        lastSite = null
        lastAtMs = 0L
        repeatClickCount = 0
        repeatFirstSite = null
        repeatFirstLabel = null
        repeatPageContext = null
    }

    /**
     * A repeat target is the same control when its visible labels match. Once two different
     * non-coordinate labels are known the answer is definitely "different target", even if the
     * hit rectangles overlap. Coordinate taps have no meaningful label, so geometry is used.
     */
    private fun isSameRepeatTarget(site: Site, label: String?): Boolean {
        val first = repeatFirstSite ?: return false
        val firstLabel = repeatFirstLabel
        val firstNamed = !firstLabel.isNullOrBlank() && !isCoordinateLabel(firstLabel)
        val currentNamed = !label.isNullOrBlank() && !isCoordinateLabel(label)
        if (firstNamed && currentNamed) return firstLabel == label
        if (firstNamed != currentNamed) return sameGeometry(first, site)
        // Both labels are coordinate-style strings; identical points still match.
        if (!label.isNullOrBlank() && firstLabel == label) return true
        return sameGeometry(first, site)
    }

    private fun sameGeometry(first: Site, current: Site): Boolean {
        if (first.packageName != current.packageName) return false
        if (!first.viewId.isNullOrBlank() &&
            first.viewId == current.viewId &&
            first.className == current.className
        ) {
            return true
        }
        if (first.left < first.right && first.top < first.bottom &&
            current.left < current.right && current.top < current.bottom &&
            first.left < current.right && current.left < first.right &&
            first.top < current.bottom && current.top < first.bottom
        ) {
            return true
        }
        val dx = (first.left + first.right) / 2 - (current.left + current.right) / 2
        val dy = (first.top + first.bottom) / 2 - (current.top + current.bottom) / 2
        return dx * dx + dy * dy <= COORDINATE_SAME_TARGET_RADIUS * COORDINATE_SAME_TARGET_RADIUS
    }

    private fun normalizeLabel(label: String?): String? =
        label?.trim()?.replace(Regex("""\s+"""), "")?.takeIf { it.isNotEmpty() }

    private fun isCoordinateLabel(label: String): Boolean =
        Regex("""^\(\s*-?\d+\s*,\s*-?\d+\s*\)$""").matches(label) ||
            Regex("""^-?\d+\s*,\s*-?\d+$""").matches(label)

    companion object {
        /** Jitter around the same coordinate target; different controls are normally far apart. */
        private const val COORDINATE_SAME_TARGET_RADIUS = 64
        /**
         * The observed failure repeated the click 7.4s after the first action: the next model
         * round alone took 3.7-8.8s. A 5s window would expire before that retry, so keep 10s.
         */
        const val DEFAULT_WINDOW_MS = 10_000L

        fun siteOf(packageName: String?, key: ElementKey): Site = Site(
            packageName = packageName,
            viewId = key.viewId,
            className = key.className,
            left = key.bounds.left,
            top = key.bounds.top,
            right = key.bounds.right,
            bottom = key.bounds.bottom
        )

        /**
         * Coordinate taps must be countable even when the controller has no node hit-test
         * snapshot. Without this, [noteClick] silently skips and an explicit repeat can loop.
         */
        fun coordinateSite(packageName: String?, x: Int, y: Int): Site = Site(
            packageName = packageName,
            viewId = null,
            className = "coordinate-tap",
            left = x,
            top = y,
            right = x,
            bottom = y
        )
    }
}