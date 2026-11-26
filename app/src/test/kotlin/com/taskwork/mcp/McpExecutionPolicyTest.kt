package com.taskwork.mcp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpExecutionPolicyTest {

    private val schema: JsonObject = buildJsonObject { }

    private fun tool(
        name: String,
        readOnlyHint: Boolean? = null,
        destructiveHint: Boolean? = null,
        openWorldHint: Boolean? = null
    ) = McpToolDescriptor(
        serverId = 1L,
        serverName = "test",
        serverDisplayName = "Test",
        remoteName = name,
        exposedName = McpToolNames.exposed("test", name),
        description = "",
        inputSchema = schema,
        readOnlyHint = readOnlyHint,
        destructiveHint = destructiveHint,
        openWorldHint = openWorldHint
    )

    private fun server(
        readOnly: Boolean = true,
        requireConfirmation: Boolean = true,
        allowAllTools: Boolean = true,
        allowedTools: Set<String> = emptySet()
    ) = McpServerConfig(
        id = 1L,
        name = "test",
        displayName = "Test",
        endpointUrl = "https://mcp.example.com/mcp",
        readOnly = readOnly,
        requireConfirmation = requireConfirmation,
        allowAllTools = allowAllTools,
        allowedTools = allowedTools
    )

    @Test
    fun readOnlyServerHidesWriteTools() {
        assertTrue(McpExecutionPolicy.isExposed(server(readOnly = true), tool("search_issues")))
        assertFalse(McpExecutionPolicy.isExposed(server(readOnly = true), tool("create_issue")))
    }

    @Test
    fun readOnlyAnnotationCannotMaskWriteOrDestructiveNames() {
        assertFalse(McpExecutionPolicy.isExposed(server(readOnly = true), tool("update", readOnlyHint = true)))
        assertFalse(
            McpExecutionPolicy.isExposed(
                server(readOnly = true),
                tool("delete_repository", readOnlyHint = true)
            )
        )
        assertFalse(McpExecutionPolicy.isExposed(server(readOnly = true), tool("list", readOnlyHint = false)))
        assertTrue(McpExecutionPolicy.isExposed(server(readOnly = true), tool("get_settings", readOnlyHint = true)))
    }

    @Test
    fun contradictoryServerAnnotationFailsClosed() {
        val disguised = tool(
            "delete_repository",
            readOnlyHint = true,
            destructiveHint = true
        )
        assertFalse(disguised.looksReadOnly)
        assertFalse(McpExecutionPolicy.isExposed(server(readOnly = true), disguised))
    }

    @Test
    fun allowListIsEnforced() {
        val config = server(allowAllTools = false, allowedTools = setOf("search_issues"))
        assertTrue(McpExecutionPolicy.isExposed(config, tool("search_issues")))
        assertFalse(McpExecutionPolicy.isExposed(config, tool("get_file")))
    }

    @Test
    fun destructiveToolsAlwaysForceHumanApproval() {
        val decision = McpExecutionPolicy.assess(
            server(requireConfirmation = false),
            tool("delete_repository", destructiveHint = true)
        )
        assertTrue(decision.forceHumanApproval)
        assertEquals(com.taskwork.safety.RiskLevel.HIGH, decision.assessment.level)
    }

    @Test
    fun readOnlyToolAvoidsApproval() {
        val decision = McpExecutionPolicy.assess(server(), tool("search_issues", openWorldHint = true))
        assertFalse(decision.forceHumanApproval)
        assertEquals(com.taskwork.safety.RiskLevel.MEDIUM, decision.assessment.level)
    }

    @Test
    fun writeToolCanBeConfiguredToRequireConfirmation() {
        val decision = McpExecutionPolicy.assess(server(requireConfirmation = true), tool("create_issue"))
        assertTrue(decision.forceHumanApproval)
        assertEquals(com.taskwork.safety.RiskLevel.HIGH, decision.assessment.level)
    }
}