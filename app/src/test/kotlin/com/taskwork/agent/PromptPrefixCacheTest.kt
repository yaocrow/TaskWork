package com.taskwork.agent

import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.ChatRole
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ToolDefinition
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PromptPrefixCacheTest {

    private val toolA = ToolDefinition(
        name = "click",
        description = "点击元素",
        parameters = buildJsonObject { put("type", "object") }
    )
    private val toolB = ToolDefinition(
        name = "input_text",
        description = "输入文字",
        parameters = buildJsonObject { put("type", "object") }
    )

    private fun request(userText: String, tools: List<ToolDefinition> = emptyList()) =
        MultimodalRequest(
            messages = listOf(
                ChatMessage(ChatRole.SYSTEM, "你是手机助手"),
                ChatMessage(ChatRole.USER, userText)
            ),
            tools = tools
        )

    @Test
    fun sameSystemAndToolsHaveSamePrefixRegardlessOfVolatileUserText() {
        val a = PromptPrefixCache.fingerprint(request("屏幕A"))
        val b = PromptPrefixCache.fingerprint(request("屏幕B"))

        assertEquals(a.systemHash, b.systemHash)
        assertEquals(a.toolsHash, b.toolsHash)
        assertEquals(a.prefixHash, b.prefixHash)
    }

    @Test
    fun changingToolCatalogueChangesThePrefix() {
        val a = PromptPrefixCache.fingerprint(request("屏幕A", listOf(toolA)))
        val b = PromptPrefixCache.fingerprint(request("屏幕A", listOf(toolA, toolB)))

        assertNotEquals(a.toolsHash, b.toolsHash)
        assertNotEquals(a.prefixHash, b.prefixHash)
        assertEquals(1, a.toolCount)
        assertEquals(2, b.toolCount)
    }

    @Test
    fun changingSystemPromptChangesThePrefix() {
        val a = PromptPrefixCache.fingerprint(
            MultimodalRequest(
                messages = listOf(
                    ChatMessage(ChatRole.SYSTEM, "规则A"),
                    ChatMessage(ChatRole.USER, "同一屏幕")
                )
            )
        )
        val b = PromptPrefixCache.fingerprint(
            MultimodalRequest(
                messages = listOf(
                    ChatMessage(ChatRole.SYSTEM, "规则B"),
                    ChatMessage(ChatRole.USER, "同一屏幕")
                )
            )
        )

        assertNotEquals(a.systemHash, b.systemHash)
        assertNotEquals(a.prefixHash, b.prefixHash)
    }
}