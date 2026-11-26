package com.taskwork.agent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Owns the single active run lease. Job, control surface and running notifications change in
 * one critical section, and stale completion cannot clear a newer run's lease.
 */
internal class RunSlot(
    private val scope: CoroutineScope,
    private val onRunningChanged: (Boolean) -> Unit
) {
    private data class ActiveRun(val runId: Long, val job: Job)

    private val lock = Any()

    @Volatile
    private var active: ActiveRun? = null

    @Volatile
    private var activeControl: RunControl? = null

    @Volatile
    private var pauseRequested = false

    @Volatile
    private var stepRequested = false

    val isRunning: Boolean get() = active?.job?.isActive == true

    fun start(runId: Long, onStart: () -> Unit, body: suspend () -> Unit): Boolean =
        synchronized(lock) {
            if (active?.job?.isActive == true) return false
            onStart()
            val launched = scope.launch { body() }
            active = ActiveRun(runId, launched)
            // The body may finish immediately, but its finish() needs this same lock. Therefore
            // true is always emitted before that run can emit false.
            runCatching { onRunningChanged(true) }
            true
        }

    fun attachControl(runId: Long, control: RunControl): Boolean = synchronized(lock) {
        val current = active ?: return false
        if (current.runId != runId) return false
        activeControl = control
        if (stepRequested) control.requestSingleStep() else if (pauseRequested) {
            control.requestPause()
        }
        true
    }

    /** Returns false when runId no longer owns the lease; stale cleanup is a no-op. */
    fun finish(runId: Long): Boolean = synchronized(lock) {
        val current = active ?: return false
        if (current.runId != runId) return false
        active = null
        activeControl = null
        pauseRequested = false
        stepRequested = false
        // Keep this inside the lease lock so a following start cannot emit true before this false.
        runCatching { onRunningChanged(false) }
        true
    }

    fun stop() {
        val control: RunControl?
        synchronized(lock) {
            pauseRequested = false
            stepRequested = false
            // Cancel before opening the pause gate so a parked run cannot execute another step.
            active?.job?.cancel()
            control = activeControl
        }
        control?.reset()
    }

    fun pause() {
        pauseRequested = true
        activeControl?.requestPause()
    }

    fun resume() {
        pauseRequested = false
        stepRequested = false
        activeControl?.requestResume()
    }

    fun stepOnce() {
        stepRequested = true
        activeControl?.requestSingleStep()
    }
}
