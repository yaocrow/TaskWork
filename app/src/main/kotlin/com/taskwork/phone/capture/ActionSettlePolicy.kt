package com.taskwork.phone.capture

/**
 * Per-action settle budgets after a successful action.
 *
 * A single 800ms ceiling was paid by every action even when the screen had already stopped
 * changing. Clicks are the only action that needs a long event window (a counter can update
 * without a structure event); input and scrolling are synchronous enough to hand back sooner.
 * The page-level policy is kept for actions that switch windows (open_app/back/system nav).
 */
object ActionSettlePolicy {
    /** Clicks can update one label in place, so keep a real event window. */
    val click = StabilityPolicy(
        pollIntervalMs = 30L,
        quietMs = 90L,
        maxWaitMs = 420L,
        minWaitMs = 40L
    )

    /** Text is written and verified by the actuator before it returns. */
    val input = StabilityPolicy(
        pollIntervalMs = 30L,
        quietMs = 60L,
        maxWaitMs = 260L,
        minWaitMs = 30L
    )

    /** A scroll gesture already occupies the previous gesture window. */
    val scroll = StabilityPolicy(
        pollIntervalMs = 30L,
        quietMs = 55L,
        maxWaitMs = 220L,
        minWaitMs = 25L
    )

    /** Window switches keep the original generous ceiling. */
    val page = StabilityPolicy(
        pollIntervalMs = 30L,
        quietMs = 120L,
        maxWaitMs = 800L,
        minWaitMs = 60L
    )

    /**
     * An in-place click may change a counter without a structure event. 300ms is enough for
     * the in-place updates this guard exists for; a navigation click changes the structure
     * revision and never enters this path.
     */
    val clickContent = ContentChangePolicy(
        pollIntervalMs = 30L,
        maxWaitMs = 300L
    )

    fun forAction(actionLabel: String): StabilityPolicy = when (actionLabel) {
        "点击", "坐标点击" -> click
        "输入文本", "坐标输入" -> input
        "滚动", "滑动" -> scroll
        else -> page
    }
}