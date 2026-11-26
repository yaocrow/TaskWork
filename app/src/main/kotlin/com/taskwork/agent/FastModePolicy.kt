package com.taskwork.agent

/**
 * Decides when a Qwen-family model may skip hidden reasoning for an action step.
 *
 * Routine follow-up steps are safe: the screen and the task are already established. A
 * first step observed while TaskWork itself is in front is also routine — the model only has
 * to open the target app, and the next observation will show the real page. A first step
 * observed inside the target app keeps full reasoning, because that is where the actual
 * question/form must be understood.
 *
 * This gate never changes the prompt or the action contract; providers that do not support
 * the fast-mode parameter simply ignore it.
 */
object FastModePolicy {
    const val TASKWORK_PACKAGE = "com.taskwork"

    fun shouldEnable(
        stepNo: Int,
        parseErrors: Int,
        foregroundPackage: String?
    ): Boolean {
        if (parseErrors > 0) return false
        if (stepNo > 1) return true
        return foregroundPackage == TASKWORK_PACKAGE
    }
}