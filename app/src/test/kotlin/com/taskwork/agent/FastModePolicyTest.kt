package com.taskwork.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastModePolicyTest {

    @Test
    fun firstStepFromTaskWorkCanSkipReasoning() {
        assertTrue(
            FastModePolicy.shouldEnable(
                stepNo = 1,
                parseErrors = 0,
                foregroundPackage = FastModePolicy.TASKWORK_PACKAGE
            )
        )
    }

    @Test
    fun firstStepInsideTargetAppKeepsReasoning() {
        assertFalse(
            FastModePolicy.shouldEnable(
                stepNo = 1,
                parseErrors = 0,
                foregroundPackage = "com.yuketang"
            )
        )
    }

    @Test
    fun routineFollowUpStepsUseFastMode() {
        assertTrue(
            FastModePolicy.shouldEnable(
                stepNo = 2,
                parseErrors = 0,
                foregroundPackage = "com.yuketang"
            )
        )
    }

    @Test
    fun parseErrorsAlwaysRestoreFullReasoning() {
        assertFalse(
            FastModePolicy.shouldEnable(
                stepNo = 3,
                parseErrors = 1,
                foregroundPackage = FastModePolicy.TASKWORK_PACKAGE
            )
        )
    }
}