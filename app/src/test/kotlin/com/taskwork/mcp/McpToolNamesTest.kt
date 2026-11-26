package com.taskwork.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolNamesTest {

    @Test
    fun exposedNameIsNamespacedAndBounded() {
        val name = McpToolNames.exposed("My Server!", "search everything / web")
        assertTrue(name.startsWith("mcp__"))
        assertTrue(name.length <= 64)
        assertTrue(name.matches(Regex("[a-z0-9_-]+")))
    }

    @Test
    fun unsafeCharactersAreReplaced() {
        assertEquals("mcp__my_server__search_web", McpToolNames.exposed("My Server", "search web"))
        assertEquals("tool", McpToolNames.safeSegment("!!!", 20))
    }

    @Test
    fun readOnlyNameHintsAreConservative() {
        assertTrue(McpToolNames.looksReadOnly("list_repositories"))
        assertTrue(McpToolNames.looksReadOnly("get_file"))
        assertTrue(McpToolNames.looksReadOnly("search_issues"))
        assertFalse(McpToolNames.looksReadOnly("create_issue"))
        assertFalse(McpToolNames.looksReadOnly("delete_repository"))
        assertFalse(McpToolNames.looksReadOnly("send_message"))
        assertFalse(McpToolNames.looksReadOnly("unknown_tool"))
    }

    @Test
    fun writeDetectionUsesTokensInsteadOfSubstrings() {
        assertTrue(McpToolNames.looksReadOnly("get_settings"))
        assertTrue(McpToolNames.looksReadOnly("list_addresses"))
        assertTrue(McpToolNames.looksReadOnly("search_metadata"))
        assertFalse(McpToolNames.looksReadOnly("search_and_replace"))
        assertFalse(McpToolNames.looksReadOnly("deleteRepo"))
        assertTrue(McpToolNames.hasWriteIntent("deleteRepo"))
        assertTrue(McpToolNames.hasDestructiveIntent("delete_repository"))
    }

    @Test
    fun prefixCheckDoesNotMatchNativePhoneTools() {
        assertTrue(McpToolNames.isMcpName("mcp__github__search"))
        assertFalse(McpToolNames.isMcpName("tap"))
        assertFalse(McpToolNames.isMcpName("mcp_tap"))
    }

    @Test
    fun utf8TruncationHonorsByteLimitAndKeepsValidText() {
        val text = "答案" + "长".repeat(100)
        val truncated = truncateUtf8(text, 80)
        assertTrue(truncated.toByteArray(Charsets.UTF_8).size <= 80)
        assertTrue(truncated.endsWith("结果已截断）"))
        assertTrue(truncated.startsWith("答案"))
    }
}
