package com.taskwork.agent

import com.taskwork.ai.provider.ToolCall
import com.taskwork.ai.provider.ToolDefinition
import com.taskwork.safety.SafetyDecision

/**
 * Optional seam for remote MCP tools. Phone actions and MCP calls share the same run loop,
 * budgets and human-approval gate, but they are different executors: MCP tools never become
 * [AgentAction] objects and therefore cannot reach the accessibility actuator directly.
 */
interface ExternalToolHost {
    /** Tools exposed for one run. The list is loaded once so prompt caching stays stable. */
    suspend fun toolDefinitions(): List<ToolDefinition>

    suspend fun execute(call: ToolCall, foregroundPackage: String?): ExternalToolResult
}

data class ExternalToolResult(
    val success: Boolean,
    val message: String,
    /** Non-null when this failure is terminal (for example a safety denial budget stop). */
    val terminalReason: StopReason? = null
)

/** Preserve the same terminal safety semantics as a device ActionResult. */
internal fun SafetyDecision.Deny.toExternalToolResult(): ExternalToolResult =
    ExternalToolResult(
        success = false,
        message = message,
        terminalReason = errorCode
            .takeIf { it in TERMINAL_ERROR_CODES }
            ?.let(::stopReasonForCode)
    )