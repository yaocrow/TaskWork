package com.taskwork.mcp

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpServerTemplatesTest {

    @Test
    fun keysAndServerNamesAreUnique() {
        val keys = McpServerTemplates.all.map { it.key }
        val names = McpServerTemplates.all.map { it.name }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun everyPresetUsesPublicHttpsEndpoint() {
        McpServerTemplates.all
            .filter { it.key != "custom" }
            .forEach { template ->
                val uri = URI(template.endpointUrl)
                assertEquals(template.key, "https", uri.scheme)
                assertTrue(template.key, uri.host.isNullOrBlank().not())
                if (template.key == "context7" || template.key == "github") {
                    assertTrue(template.key, template.headerTemplate.contains("<YOUR_"))
                }
            }
    }

    @Test
    fun searchTemplatesMatchDocumentedEndpoints() {
        val exa = McpServerTemplates.byKey("exa_search")!!
        assertEquals("https://mcp.exa.ai/mcp", exa.endpointUrl)
        assertTrue(exa.headerTemplate.isEmpty())
        assertTrue(exa.note.contains("x-api-key"))
        assertTrue(exa.note.contains("免密"))

        val tavily = McpServerTemplates.byKey("tavily_search")!!
        assertEquals("https://mcp.tavily.com/mcp/", tavily.endpointUrl)
        assertTrue(tavily.headerTemplate.isEmpty())
        assertTrue(tavily.note.contains("Authorization: Bearer"))
        assertTrue(tavily.note.contains("免密"))
    }

    @Test
    fun customTemplateStartsWithEmptyEndpointAndHeaders() {
        val custom = McpServerTemplates.byKey("custom")!!
        assertEquals("", custom.endpointUrl)
        assertEquals("", custom.headerTemplate)
        assertNull(McpServerTemplates.byKey("missing"))
    }

    @Test
    fun newConfigIsDisabledReadOnlyAndRequiresConfirmation() {
        val config = McpServerTemplates.toConfig(McpServerTemplates.byKey("github")!!, now = 123L)
        assertEquals("github", config.name)
        assertFalse(config.enabled)
        assertTrue(config.readOnly)
        assertTrue(config.requireConfirmation)
        assertEquals("github", config.templateKey)
        assertEquals(123L, config.createdAt)
        assertEquals(123L, config.updatedAt)
    }
}