package com.taskwork.agent

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How the run loop is allowed to proceed.
 *
 * - RUNNING: execute steps back to back.
 * - PAUSED: finish the action already in flight, then wait before reading the screen again.
 * - STEP: execute exactly one more step, then fall back to PAUSED.
 */
enum class RunControlMode { RUNNING, PAUSED, STEP }

/**
 * Cooperative pause gate shared by the coordinator (UI/notification) and [PhoneAgent].
 *
 * The gate is checked at the top of every loop iteration, never in the middle of a tap or a
 * swipe. Pausing therefore cannot leave a half-executed batch behind, and the model is not
 * called while the user is inspecting the screen.
 */
class RunControl(
    private val onModeChanged: (RunControlMode) -> Unit = {}
) {

    private val _mode = MutableStateFlow(RunControlMode.RUNNING)
    val mode: StateFlow<RunControlMode> = _mode.asStateFlow()

    // CONFLATED: one pending wake-up is enough regardless of how many times the user taps.
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun requestPause() {
        if (_mode.value != RunControlMode.PAUSED) setMode(RunControlMode.PAUSED)
    }

    fun requestResume() {
        setMode(RunControlMode.RUNNING)
        wake.trySend(Unit)
    }

    /** Allow exactly one step from a paused state (or arm step mode while running). */
    fun requestSingleStep() {
        setMode(RunControlMode.STEP)
        wake.trySend(Unit)
    }

    /** Suspends while paused. Returns immediately for RUNNING and STEP. */
    suspend fun beforeStep() {
        while (true) {
            when (_mode.value) {
                RunControlMode.RUNNING, RunControlMode.STEP -> return
                RunControlMode.PAUSED -> wake.receive()
            }
        }
    }

    /** Called once a step has fully finished; STEP mode pauses for the next round. */
    fun afterStep() {
        if (_mode.value == RunControlMode.STEP) setMode(RunControlMode.PAUSED)
    }

    /** True while the loop is waiting at the gate (STEP mode is not paused). */
    val isPaused: Boolean get() = _mode.value == RunControlMode.PAUSED

    // Wall-clock bookkeeping so the run deadline can ignore paused time even when the loop
    // itself is CPU-bound and never suspends (a fast local model, for example).
    @Volatile
    private var pausedAccumulatedNanos = 0L

    @Volatile
    private var pausedSinceNanos = 0L

    /** Active (non-paused) milliseconds elapsed since [startedAtNanos]. */
    fun activeMillisSince(startedAtNanos: Long): Long {
        val now = System.nanoTime()
        val since = pausedSinceNanos
        val paused = pausedAccumulatedNanos + if (since != 0L) (now - since).coerceAtLeast(0L) else 0L
        return ((now - startedAtNanos) - paused).coerceAtLeast(0L) / 1_000_000L
    }

    /** Wake any waiter and return to normal execution; used when a run is abandoned. */
    fun reset() {
        setMode(RunControlMode.RUNNING)
        pausedAccumulatedNanos = 0L
        pausedSinceNanos = 0L
        // Release a coroutine parked in [beforeStep], then drain the duplicate so the
        // next run starts clean.
        wake.trySend(Unit)
        while (wake.tryReceive().isSuccess) {
            // Drain any stale wake-up from a previous run.
        }
    }

    private fun setMode(mode: RunControlMode) {
        if (_mode.value == mode) return
        if (mode == RunControlMode.PAUSED) {
            pausedSinceNanos = System.nanoTime()
        } else {
            val since = pausedSinceNanos
            if (since != 0L) {
                pausedAccumulatedNanos += (System.nanoTime() - since).coerceAtLeast(0L)
                pausedSinceNanos = 0L
            }
        }
        _mode.value = mode
        onModeChanged(mode)
    }
}

/** Thrown by [withPausableDeadline] when active (non-paused) time exceeds the budget. */
class RunDeadlineExceeded : Exception("Run deadline exceeded")

/**
 * Runs [block] with a deadline that only counts time spent in RUNNING/STEP mode.
 *
 * A plain withTimeout keeps ticking while the user has the run paused, so inspecting a
 * screen for a few minutes could silently kill the task. The watchdog here stops decrementing
 * while [RunControl.isPaused] is true, while still cancelling an in-flight HTTP call the
 * moment the active budget is really exhausted.
 */
suspend fun <T> withPausableDeadline(
    limitMs: Long,
    control: RunControl,
    block: suspend () -> T
): T = coroutineScope {
    val watchdog = launch {
        var remaining = limitMs.coerceAtLeast(1L)
        while (remaining > 0) {
            val tick = minOf(100L, remaining)
            delay(tick)
            if (!control.isPaused) remaining -= tick
        }
        throw RunDeadlineExceeded()
    }
    try {
        block()
    } finally {
        watchdog.cancel()
    }
}
