package com.taskwork.safety

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TaskBudgetDefaultsTest {

    @Test
    fun defaultsAllowFiftyActionsAndSixtyApiRequests() {
        val budget = ActionBudget()
        repeat(ActionBudget.DEFAULT_MAX_STEPS) { assertNull(budget.acquireStep()) }
        assertNotNull(budget.acquireStep())

        repeat(ActionBudget.DEFAULT_MAX_API_REQUESTS) { assertNull(budget.acquireApiRequest()) }
        assertNotNull(budget.acquireApiRequest())
    }

    @Test
    fun configuredStepCapStillStopsAtTheCap() {
        val budget = ActionBudget()
        budget.configure(maxSteps = 30, maxApiRequests = 60)
        repeat(30) { assertNull(budget.acquireStep()) }
        assertNotNull(budget.acquireStep())
    }

    @Test
    fun configuredApiCapStillStopsAtTheCap() {
        val budget = ActionBudget()
        budget.configure(maxSteps = 50, maxApiRequests = 30)
        repeat(30) { assertNull(budget.acquireApiRequest()) }
        assertNotNull(budget.acquireApiRequest())
    }
}
