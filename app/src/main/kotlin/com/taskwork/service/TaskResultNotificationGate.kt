package com.taskwork.service

/**
 * Decides whether a finished run should post its result notification.
 *
 * A run can finish before AgentTaskService receives its first running state; the 404ms
 * local repeat tail is a real case. Gating the notification on a previously observed
 * running frame would drop exactly the fastest task completions, leaving the user in the
 * target app with no result signal.
 */
internal object TaskResultNotificationGate {

    fun shouldPost(endedRunId: Long, lastNotifiedRunId: Long?): Boolean =
        endedRunId > 0 && endedRunId != lastNotifiedRunId
}