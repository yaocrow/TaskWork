package com.taskwork.mcp

import com.taskwork.safety.RiskAssessment
import com.taskwork.safety.RiskCategory
import com.taskwork.safety.RiskLevel

data class McpPolicyDecision(
    val assessment: RiskAssessment,
    val forceHumanApproval: Boolean
)

/**
 * MCP servers are untrusted external tools. Their annotations are only hints, so the local
 * policy is deliberately conservative and independent of the model's reasoning.
 */
object McpExecutionPolicy {
    fun assess(server: McpServerConfig, tool: McpToolDescriptor): McpPolicyDecision {
        val destructive = tool.destructiveHint == true ||
            McpToolNames.hasDestructiveIntent(tool.remoteName)
        val write = !tool.looksReadOnly || McpToolNames.hasWriteIntent(tool.remoteName)
        val level = when {
            destructive -> RiskLevel.HIGH
            write -> RiskLevel.HIGH
            tool.openWorldHint == true -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }
        val reason = when {
            destructive -> "外部 MCP 工具可能删除、转账或执行不可逆操作"
            write -> "外部 MCP 写操作会修改远端数据"
            tool.openWorldHint == true -> "外部 MCP 工具会访问开放的互联网数据"
            else -> "外部 MCP 只读查询"
        }
        return McpPolicyDecision(
            assessment = RiskAssessment(
                level = level,
                category = RiskCategory.UNKNOWN_TARGET,
                reason = "$reason（${server.displayName} / ${tool.remoteName}）",
                matchedKeyword = tool.remoteName
            ),
            // Destructive tools always require a human; configurable confirmation covers
            // other writes. A server marked read-only never reaches this branch with a write.
            forceHumanApproval = destructive || (server.requireConfirmation && write)
        )
    }

    fun isExposed(server: McpServerConfig, tool: McpToolDescriptor): Boolean {
        if (!server.allowAllTools && tool.remoteName !in server.allowedTools) return false
        if (server.readOnly && !tool.looksReadOnly) return false
        return true
    }
}