package com.taskwork.mcp

import java.net.InetAddress
import java.net.URI

/**
 * Endpoint validation for remote MCP servers.
 *
 * HTTPS is mandatory. Credentials in the URL are rejected because they leak into logs, crash
 * reports and the settings UI. Loopback, LAN, link-local, CGNAT and other reserved addresses
 * are rejected as well: a remote plugin must not become a bridge to services on the phone, the
 * user's home network, or cloud metadata endpoints.
 *
 * [isBlockedAddress] is also used by the HTTP client's DNS resolver, so a public hostname that
 * resolves to a private address is rejected at connection time as well.
 */
object McpUrlPolicy {
    private val IPV4_STYLE = Regex("^[0-9.]+$")

    fun validate(raw: String): McpUrlDecision {
        val value = raw.trim()
        if (value.isEmpty()) return McpUrlDecision(error = "服务器地址不能为空")
        if (value.length > MAX_URL_CHARS) {
            return McpUrlDecision(error = "服务器地址过长（最多 $MAX_URL_CHARS 字符）")
        }
        if (value.any { it.isWhitespace() }) {
            return McpUrlDecision(error = "服务器地址不能包含空格")
        }
        val uri = try {
            URI(value)
        } catch (e: Exception) {
            return McpUrlDecision(error = "服务器地址格式不正确")
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return McpUrlDecision(error = "只允许 https:// 的远程 MCP 服务器")
        }
        if (uri.userInfo != null) {
            return McpUrlDecision(error = "不要把账号或密码写进 URL，请改用鉴权头")
        }
        if (uri.host.isNullOrBlank()) {
            return McpUrlDecision(error = "服务器地址缺少主机名")
        }
        if (uri.fragment != null) {
            return McpUrlDecision(error = "服务器地址不能包含 # 片段")
        }
        val host = uri.host.lowercase().trimEnd('.')
        val bareHost = host.removePrefix("[").removeSuffix("]")
        if (isBlockedHost(bareHost)) {
            return McpUrlDecision(error = "出于安全原因，不允许连接本机、局域网、链路本地或保留地址")
        }
        val normalized = URI(
            "https",
            null,
            host,
            if (uri.port == -1) -1 else uri.port,
            uri.path.ifBlank { "/" },
            uri.query,
            null
        ).toString()
        return McpUrlDecision(normalized = normalized)
    }

    /** True for hostnames/IP literals that must never be contacted by an MCP server. */
    fun isBlockedHost(host: String): Boolean {
        val value = host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
        if (value.isEmpty()) return true
        if (value == "localhost" || value.endsWith(".localhost")) return true
        if (value in BLOCKED_HOSTNAMES) return true
        if (value.contains('%')) return true // IPv6 zone identifier, typically link-local

        if (value.contains(':')) {
            val address = runCatching { InetAddress.getByName(value) }.getOrNull() ?: return true
            return isBlockedAddress(address)
        }

        if (IPV4_STYLE.matches(value)) {
            val octets = parseIpv4(value) ?: return true
            return isBlockedIpv4(octets)
        }
        return false
    }

    /** True for a resolved address in a private, loopback, link-local, CGNAT or reserved range. */
    fun isBlockedAddress(address: InetAddress): Boolean {
        val bytes = address.address
        return when (bytes.size) {
            4 -> isBlockedIpv4(bytes.map { it.toInt() and 0xFF })
            16 -> isBlockedIpv6(bytes)
            else -> true
        }
    }

    fun isLoopback(host: String): Boolean {
        val value = host.lowercase().removePrefix("[").removeSuffix("]")
        return value == "localhost" || value.endsWith(".localhost") ||
            value == "::1" || value.startsWith("127.")
    }

    private fun parseIpv4(value: String): List<Int>? {
        val parts = value.split('.')
        if (parts.size != 4) return null
        val octets = ArrayList<Int>(4)
        for (part in parts) {
            if (part.isEmpty() || part.length > 3) return null
            // Leading zeroes are interpreted as octal by some resolvers; reject them.
            if (part.length > 1 && part.startsWith('0')) return null
            val number = part.toIntOrNull() ?: return null
            if (number !in 0..255) return null
            octets += number
        }
        return octets
    }

    private fun isBlockedIpv4(bytes: List<Int>): Boolean {
        val a = bytes[0]
        val b = bytes[1]
        val c = bytes[2]
        return a == 0 ||                                      // this network / unspecified
            a == 10 ||                                        // RFC 1918
            a == 127 ||                                       // loopback
            (a == 100 && b in 64..127) ||                     // CGNAT, incl. 100.100.100.200
            (a == 169 && b == 254) ||                         // link-local / metadata
            (a == 172 && b in 16..31) ||                      // RFC 1918
            (a == 192 && b == 0 && c == 0) ||                 // IETF protocol assignments
            (a == 192 && b == 0 && c == 2) ||                 // TEST-NET-1
            (a == 192 && b == 88 && c == 99) ||               // deprecated 6to4 relay
            (a == 192 && b == 168) ||                         // RFC 1918
            (a == 198 && (b == 18 || b == 19)) ||             // benchmarking
            (a == 198 && b == 51 && c == 100) ||              // TEST-NET-2
            (a == 203 && b == 0 && c == 113) ||               // TEST-NET-3
            a >= 224                                           // multicast and reserved
    }

    private fun isBlockedIpv6(bytes: ByteArray): Boolean {
        val first = bytes[0].toInt() and 0xFF
        // Only global unicast (2000::/3) is allowed. This rejects ::, ::1, fc00::/7,
        // fe80::/10, ff00::/8 and IPv4-mapped addresses such as ::ffff:127.0.0.1.
        if ((first and 0xE0) != 0x20) return true
        // 2001:db8::/32 is documentation-only.
        if (first == 0x20 && (bytes[1].toInt() and 0xFF) == 0x01 &&
            (bytes[2].toInt() and 0xFF) == 0x0D && (bytes[3].toInt() and 0xFF) == 0xB8
        ) {
            return true
        }
        return false
    }

    private const val MAX_URL_CHARS = 2_048
    private val BLOCKED_HOSTNAMES = setOf(
        "localhost.localdomain",
        "metadata.google.internal",
        "metadata.goog",
        "instance-data",
        "instance-data.ec2.internal"
    )
}
