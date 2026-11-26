package com.taskwork.safety

/**
 * Hard limits for a single task run, owned locally (the model cannot raise them).
 *
 * Three independent brakes:
 *  - step budget: total actions per task;
 *  - API budget: total model requests per task (one model call per loop iteration);
 *  - failure streak: consecutive failed actions, which usually means the agent has lost the
 *    screen and is now flailing.
 *
 * The step/API caps are reconfigured from the user's preferences at task start via
 * [configure]; the constructor values only act as safe defaults.
 */
class ActionBudget(
    private val maxSteps: Int = DEFAULT_MAX_STEPS,
    private val maxConsecutiveFailures: Int = DEFAULT_MAX_FAILURES
) {
    private var stepCap: Int = maxSteps
    private var maxApiRequests: Int = DEFAULT_MAX_API_REQUESTS

    private var steps = 0
    private var failures = 0
    private var apiCalls = 0

    var taskLabel: String = ""
        private set

    val usedSteps: Int get() = steps
    val usedApiRequests: Int get() = apiCalls
    val remainingSteps: Int get() = (stepCap - steps).coerceAtLeast(0)

    /** Applies the user-configured caps. Called once when a task begins. */
    @Synchronized
    fun configure(maxSteps: Int, maxApiRequests: Int) {
        this.stepCap = maxSteps.coerceAtLeast(1)
        this.maxApiRequests = maxApiRequests.coerceAtLeast(1)
    }

    @Synchronized
    fun reset(label: String = "") {
        steps = 0
        failures = 0
        apiCalls = 0
        taskLabel = label
    }

    /** @return null when the step is allowed, otherwise the reason to stop. */
    @Synchronized
    fun acquireStep(): String? {
        if (failures >= maxConsecutiveFailures) {
            return "连续 $failures 次操作失败，已停止（可能是界面已变化或目标不存在）"
        }
        if (steps >= stepCap) {
            return "本任务动作次数已达上限（$stepCap 步），已停止"
        }
        steps++
        return null
    }

    /**
     * Reserves one model request. @return null when allowed, otherwise the reason to stop.
     * Checked by the agent loop immediately before calling the provider.
     */
    @Synchronized
    fun acquireApiRequest(): String? {
        if (apiCalls >= maxApiRequests) {
            return "本任务模型请求次数已达上限（$maxApiRequests 次），已停止"
        }
        apiCalls++
        return null
    }

    /** @return null while the streak is tolerable, otherwise the reason to stop. */
    @Synchronized
    fun recordResult(success: Boolean): String? {
        failures = if (success) 0 else failures + 1
        return if (failures >= maxConsecutiveFailures) {
            "连续 $failures 次操作失败，已停止（可能是界面已变化或目标不存在）"
        } else {
            null
        }
    }

    companion object {
        const val DEFAULT_MAX_STEPS = 50
        const val DEFAULT_MAX_FAILURES = 3
        const val DEFAULT_MAX_API_REQUESTS = 60
    }
}
