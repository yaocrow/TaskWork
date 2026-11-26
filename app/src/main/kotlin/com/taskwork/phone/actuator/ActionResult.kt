package com.taskwork.phone.actuator

/** How an action was ultimately performed. */
enum class ActionMethod {
    NODE_ACTION,
    ANCESTOR_CLICK,
    GESTURE,
    GLOBAL_ACTION,
    APP_LAUNCH,
    SET_TEXT,

    /** Text was placed via the clipboard and an accessibility paste action. */
    CLIPBOARD_PASTE,
    NONE
}

/**
 * Structured result of one actuation. [needsRefresh] tells the caller whether the screen
 * should be re-read. A gesture that may have partially executed is never auto-retried by
 * the actuator itself.
 */
data class ActionResult(
    val success: Boolean,
    val method: ActionMethod,
    val message: String,
    val durationMs: Long,
    val foregroundPackage: String?,
    val needsRefresh: Boolean = true,
    val errorCode: String? = null,
    /**
     * Package this action explicitly launched, when [method] is [ActionMethod.APP_LAUNCH].
     * The controller uses it to wait for the cold-start transition before the next observe.
     */
    val launchedPackage: String? = null
)


