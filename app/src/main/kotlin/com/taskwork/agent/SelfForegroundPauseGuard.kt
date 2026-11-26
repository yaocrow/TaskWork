package com.taskwork.agent

import kotlinx.coroutines.delay

/**
 * Pauses a run while the user is looking at TaskWork itself.
 *
 * The agent must leave the target app in the foreground to act on it. Opening TaskWork to
 * inspect progress used to interrupt an in-flight batch and surface SCREEN_CHANGED. This
 * guard treats that visit as an intentional pause: it only arms after the run has actually
 * left TaskWork once, pauses at the next loop boundary, and resumes automatically when the
 * target app is back in front.
 *
 * It never overrides a pause the user requested manually, and it never pauses a run that
 * has not yet reached another app (the initial TaskWork screen is the task-entry screen).
 */
class SelfForegroundPauseGuard(
    private val selfPackageName: String,
    private val foregroundPackage: () -> String?,
    private val control: RunControl,
    private val pollIntervalMs: Long = 250L,
    /** Keep the target foreground for this long before resuming: app switches repaint. */
    private val resumeGraceMs: Long = 2_000L,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val onAutoPauseChanged: (Boolean) -> Unit = {}
) {

    @Volatile
    private var autoPaused = false

    /** Armed only after the target app has been observed once. */
    private var leftSelf = false

    /** The app that was in front when TaskWork interrupted the run. */
    private var targetPackage: String? = null

    /** When the target first came back; null until a stable-return window starts. */
    private var targetSinceMs: Long? = null

    val isAutoPaused: Boolean get() = autoPaused

    /**
     * Called when the user takes manual control. A later automatic resume must not undo a
     * deliberate pause, and a manual resume must not leave a stale auto-pause label behind.
     */
    fun releaseAutoPause() {
        // A manual resume is a fresh start from wherever the run was. Do not immediately
        // auto-pause again just because TaskWork is still in front for one frame; re-arm
        // only after the target app has actually been observed.
        leftSelf = false
        if (!autoPaused) return
        autoPaused = false
        targetSinceMs = null
        onAutoPauseChanged(false)
    }

    suspend fun run() {
        while (true) {
            tick()
            delay(pollIntervalMs)
        }
    }

    private fun tick() {
        val packageName = foregroundPackage()
        if (packageName != null && packageName != selfPackageName) {
            leftSelf = true
            if (!autoPaused) targetPackage = packageName
        }
        if (!leftSelf) return

        if (packageName == selfPackageName) {
            targetSinceMs = null
            if (!autoPaused && control.mode.value == RunControlMode.RUNNING) {
                control.requestPause()
                autoPaused = true
                onAutoPauseChanged(true)
            }
            return
        }

        if (autoPaused && packageName != null && packageName == targetPackage) {
            val since = targetSinceMs ?: nowMs().also { targetSinceMs = it }
            if (nowMs() - since < resumeGraceMs) return
            autoPaused = false
            targetSinceMs = null
            onAutoPauseChanged(false)
            control.requestResume()
        }
    }
}
