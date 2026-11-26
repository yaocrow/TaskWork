package com.taskwork.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderPresetTest {

    @Test
    fun everyPresetHasIdentityAndProtocol() {
        ProviderType.entries.forEach { type ->
            assertTrue("displayName of $type", type.displayName.isNotBlank())
            assertTrue("group of $type", type.group.isNotBlank())
        }
        assertEquals(ProviderType.entries.size, ProviderType.selectable.size)
    }

    @Test
    fun ccSwitchCatalogCoversMajorVendorsAndProtocols() {
        val protocols = ProviderType.entries.map { it.protocol }.toSet()
        assertTrue(ProviderProtocol.OPENAI_CHAT in protocols)
        assertTrue(ProviderProtocol.ANTHROPIC_MESSAGES in protocols)
        assertTrue(ProviderProtocol.GEMINI_NATIVE in protocols)
        assertTrue(ProviderProtocol.OLLAMA_CHAT in protocols)

        listOf(
            ProviderType.OPENAI, ProviderType.ANTHROPIC, ProviderType.GEMINI,
            ProviderType.DEEPSEEK, ProviderType.MOONSHOT, ProviderType.QWEN,
            ProviderType.ZHIPU, ProviderType.SILICONFLOW, ProviderType.OPENROUTER,
            ProviderType.GROQ, ProviderType.MISTRAL, ProviderType.XAI,
            ProviderType.OLLAMA, ProviderType.LM_STUDIO, ProviderType.CUSTOM
        ).forEach { assertTrue(it in ProviderType.entries) }
    }

    @Test
    fun cloudPresetsRequireKeysButLocalOnesDoNot() {
        assertTrue(ProviderType.OPENAI.requiresApiKey)
        assertTrue(ProviderType.ANTHROPIC.requiresApiKey)
        assertTrue(ProviderType.GEMINI.requiresApiKey)
        assertFalse(ProviderType.OLLAMA.requiresApiKey)
        assertFalse(ProviderType.LM_STUDIO.requiresApiKey)
    }

    @Test
    fun legacyGeminiOpenAiEndpointKeepsCompatibleProtocol() {
        assertEquals(
            ProviderProtocol.OPENAI_CHAT,
            ProviderType.GEMINI.legacyProtocol("https://generativelanguage.googleapis.com/v1beta/openai")
        )
        assertEquals(
            ProviderProtocol.GEMINI_NATIVE,
            ProviderType.GEMINI.legacyProtocol("https://generativelanguage.googleapis.com/v1beta")
        )
    }

    @Test
    fun presetLookupFallsBackToCustom() {
        assertEquals(ProviderType.OPENAI, ProviderType.fromName("openai"))
        assertEquals(ProviderType.CUSTOM, ProviderType.fromName("not-a-vendor"))
        assertEquals(ProviderType.CUSTOM, ProviderType.fromName(null))
    }
}
