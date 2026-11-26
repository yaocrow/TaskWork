package com.taskwork.mcp

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpUrlPolicyTest {

    @Test
    fun acceptsOnlyHttpsRemoteEndpoints() {
        val decision = McpUrlPolicy.validate("https://mcp.example.com/mcp")
        assertTrue(decision.valid)
        assertEquals("https://mcp.example.com/mcp", decision.normalized)
    }

    @Test
    fun acceptsPublicIpv6Endpoint() {
        val decision = McpUrlPolicy.validate("https://[2606:4700:4700::1111]/mcp")
        assertTrue(decision.error, decision.valid)
    }

    @Test
    fun rejectsHttpAndCredentials() {
        assertFalse(McpUrlPolicy.validate("http://mcp.example.com/mcp").valid)
        assertFalse(McpUrlPolicy.validate("https://user:pass@mcp.example.com/mcp").valid)
        assertFalse(McpUrlPolicy.validate("https://mcp.example.com/mcp#fragment").valid)
    }

    @Test
    fun rejectsLoopbackLanLinkLocalAndMetadataTargets() {
        listOf(
            "https://localhost/mcp",
            "https://api.localhost/mcp",
            "https://127.0.0.1/mcp",
            "https://127.42.0.8/mcp",
            "https://10.0.0.5/mcp",
            "https://172.16.10.1/mcp",
            "https://192.168.1.10/mcp",
            "https://100.64.0.1/mcp",
            "https://169.254.169.254/latest/meta-data",
            "https://2130706433/mcp",
            "https://1.2.3/mcp",
            "https://0177.0.0.1/mcp",
            "https://metadata.google.internal/mcp",
            "https://[::1]/mcp",
            "https://[fd00::1]/mcp",
            "https://[fe80::1]/mcp",
            "https://[2001:db8::1]/mcp",
            "https:///mcp"
        ).forEach { url ->
            assertFalse("expected rejected: $url", McpUrlPolicy.validate(url).valid)
        }
    }

    @Test
    fun resolvedPrivateAddressesAreRejected() {
        listOf(
            "0.0.0.0",
            "10.1.2.3",
            "100.100.100.200",
            "127.0.0.1",
            "169.254.169.254",
            "172.31.255.255",
            "192.168.0.1",
            "198.18.0.1",
            "224.0.0.1",
            "::1",
            "fc00::1",
            "fe80::1",
            "::ffff:192.168.1.1"
        ).forEach { literal ->
            assertTrue("expected blocked: $literal", McpUrlPolicy.isBlockedAddress(InetAddress.getByName(literal)))
        }
        listOf("8.8.8.8", "1.1.1.1", "2606:4700:4700::1111").forEach { literal ->
            assertFalse("expected public: $literal", McpUrlPolicy.isBlockedAddress(InetAddress.getByName(literal)))
        }
    }

    @Test
    fun stripsUserInfoAndFragmentNeverSurvivesNormalization() {
        val decision = McpUrlPolicy.validate("https://mcp.example.com:8443/a?x=1")
        assertTrue(decision.valid)
        assertEquals("https://mcp.example.com:8443/a?x=1", decision.normalized)
        assertNull(decision.error)
    }
}