package com.taskwork.agent

import com.taskwork.safety.RiskCategory
import com.taskwork.safety.RiskLevel
import com.taskwork.safety.SafetyDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalToolHostTest {

    private fun denial(code: String) = SafetyDecision.Deny(
        errorCode = code,
        message = "blocked",
        level = RiskLevel.HIGH,
        category = RiskCategory.UNKNOWN_TARGET
    )

    @Test
    fun approvalDenialIsTerminalForExternalTools() {
        assertEquals(StopReason.APPROVAL, denial("APPROVAL_DENIED").toExternalToolResult().terminalReason)
    }

    @Test
    fun budgetDenialIsTerminalForExternalTools() {
        assertEquals(StopReason.BUDGET, denial("STEP_BUDGET_EXCEEDED").toExternalToolResult().terminalReason)
    }

    @Test
    fun forbiddenDenialIsTerminalForExternalTools() {
        assertEquals(StopReason.FORBIDDEN, denial("FORBIDDEN_ACTION").toExternalToolResult().terminalReason)
    }

    @Test
    fun ordinaryToolFailureDoesNotInventATerminalReason() {
        assertNull(denial("TOOL_NOT_FOUND").toExternalToolResult().terminalReason)
    }
}
