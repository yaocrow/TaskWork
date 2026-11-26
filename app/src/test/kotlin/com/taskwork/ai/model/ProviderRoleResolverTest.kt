package com.taskwork.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRoleResolverTest {

    private fun provider(id: Long, name: String, isDefault: Boolean = false) = ProviderConfig(
        id = id,
        name = name,
        type = ProviderType.CUSTOM,
        baseUrl = "https://example.test/v1",
        modelName = "model-$id",
        isDefault = isDefault
    )

    @Test
    fun fallsBackToTheDefaultProviderForEveryRole() {
        val roles = ProviderRoleResolver.resolve(
            listOf(provider(1, "one"), provider(2, "two", isDefault = true))
        )
        assertEquals(2L, roles?.execution?.id)
        assertEquals(2L, roles?.fast?.id)
        assertEquals(2L, roles?.verification?.id)
    }

    @Test
    fun assignsAllThreeRolesIndependently() {
        val roles = ProviderRoleResolver.resolve(
            configs = listOf(provider(1, "one"), provider(2, "two"), provider(3, "three")),
            executionProviderId = 1,
            fastProviderId = 2,
            verificationProviderId = 3
        )
        assertEquals(1L, roles?.execution?.id)
        assertEquals(2L, roles?.fast?.id)
        assertEquals(3L, roles?.verification?.id)
    }

    @Test
    fun staleRoleIdsFallBackToExecution() {
        val roles = ProviderRoleResolver.resolve(
            configs = listOf(provider(1, "one")),
            executionProviderId = 1,
            fastProviderId = 99,
            verificationProviderId = 100
        )
        assertEquals(1L, roles?.execution?.id)
        assertEquals(1L, roles?.fast?.id)
        assertEquals(1L, roles?.verification?.id)
    }

    @Test
    fun emptyConfigurationHasNoRoles() {
        assertNull(ProviderRoleResolver.resolve(emptyList()))
        assertTrue(ProviderRoleResolver.resolve(emptyList()) == null)
    }
}
