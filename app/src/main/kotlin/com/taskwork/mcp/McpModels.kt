package com.taskwork.mcp

import com.taskwork.safety.RiskLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * A user-configured remote MCP server.
 *
 * Only Streamable HTTP servers are supported: an Android phone cannot launch a local stdio
 * process, and unpacking a Node/Python runtime into the APK would make the app far heavier
 * than the plugin feature is worth. The endpoint is always validated before a connection.
 */
data class McpServerConfig(
    val id: Long = 0L,
    val name: String,
    val displayName: String,
    val endpointUrl: String,
    val enabled: Boolean = false,
    /** When true, only tools that explicitly/fairly clearly look read-only are exposed. */
    val readOnly: Boolean = true,
    /** Ask the human before write/destructive tools run. Read-only tools never prompt. */
    val requireConfirmation: Boolean = true,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
    val allowAllTools: Boolean = true,
    val allowedTools: Set<String> = emptySet(),
    val templateKey: String = "",
    /** Kept only in memory for a connection; never written to Room or logs in plaintext. */
    val headers: Map<String, String> = emptyMap(),
    val hasStoredHeaders: Boolean = false,
    val cachedTools: List<McpToolDescriptor> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val enabledToolCount: Int
        get() = cachedTools.count { allowAllTools || it.remoteName in allowedTools }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L
        const val MIN_TIMEOUT_MS = 3_000L
        const val MAX_TIMEOUT_MS = 120_000L
        const val DEFAULT_MAX_RESPONSE_BYTES = 64 * 1024
        const val MIN_MAX_RESPONSE_BYTES = 8 * 1024
        const val MAX_MAX_RESPONSE_BYTES = 512 * 1024
    }
}

/** One tool advertised by an MCP server, after namespace and safety filtering. */
@Serializable
data class McpToolDescriptor(
    val serverId: Long,
    val serverName: String,
    val serverDisplayName: String,
    val remoteName: String,
    val exposedName: String,
    val title: String? = null,
    val description: String = "",
    val inputSchema: JsonObject,
    val readOnlyHint: Boolean? = null,
    val destructiveHint: Boolean? = null,
    val idempotentHint: Boolean? = null,
    val openWorldHint: Boolean? = null
) {
    /**
     * Conservative local inference, because server annotations are only hints.
     *
     * A malicious or buggy server can claim every tool is read-only. Explicit destructive
     * annotations and write verbs in the tool name therefore override a positive hint.
     */
    val looksReadOnly: Boolean
        get() = when {
            destructiveHint == true -> false
            McpToolNames.hasWriteIntent(remoteName) -> false
            readOnlyHint == false -> false
            readOnlyHint == true -> true
            else -> McpToolNames.looksReadOnly(remoteName)
        }

    val requiresHumanApproval: Boolean
        get() = destructiveHint == true || !looksReadOnly
}

data class McpDiscoveryResult(
    val tools: List<McpToolDescriptor> = emptyList(),
    val error: String? = null
) {
    val ok: Boolean get() = error == null
}

data class McpCallResult(
    val success: Boolean,
    val content: String,
    val errorCode: String? = null,
    val terminalReason: String? = null
)

/** Pure name rules shared by the registry, the UI and unit tests. */
object McpToolNames {
    const val PREFIX = "mcp__"
    private val SAFE = Regex("[^a-z0-9_-]+")
    private val READ_ONLY_HINTS = setOf(
        "search", "get", "list", "read", "query", "fetch", "lookup", "find", "retrieve",
        "resolve", "docs", "documentation", "weather", "status", "describe", "show", "view",
        "info", "details", "metadata", "exists", "check", "count", "stat", "stats", "history",
        "diff", "log", "logs", "preview", "directory", "contents"
    )
    private val DESTRUCTIVE_HINTS = setOf(
        "delete", "remove", "drop", "destroy", "wipe", "purge", "reset", "transfer",
        "payment", "purchase", "checkout", "pay", "revoke"
    )
    private val WRITE_HINTS = setOf(
        "create", "update", "write", "send", "publish", "post", "merge", "close", "comment",
        "upload", "archive", "rename", "move", "edit", "replace", "overwrite", "add", "set", "put", "patch", "apply",
        "run", "execute", "trigger", "submit", "deploy", "install", "uninstall", "save",
        "store", "approve", "accept", "reject", "cancel", "clear", "mark", "modify", "insert",
        "append"
    ) + DESTRUCTIVE_HINTS
    private val CAMEL_BOUNDARY = Regex("([a-z0-9])([A-Z])")
    private val ACRONYM_BOUNDARY = Regex("([A-Z]+)([A-Z][a-z])")
    private val NON_TOKEN = Regex("[^a-z0-9]+")

    /** Split snake_case, kebab-case and camelCase without substring false positives. */
    private fun tokens(name: String): Set<String> = name
        .replace(ACRONYM_BOUNDARY, "$1_$2")
        .replace(CAMEL_BOUNDARY, "$1_$2")
        .lowercase()
        .split(NON_TOKEN)
        .filter { it.isNotBlank() }
        .toSet()

    fun hasWriteIntent(remoteName: String): Boolean =
        tokens(remoteName).any { it in WRITE_HINTS }

    fun hasDestructiveIntent(remoteName: String): Boolean =
        tokens(remoteName).any { it in DESTRUCTIVE_HINTS }

    fun looksReadOnly(remoteName: String): Boolean {
        val nameTokens = tokens(remoteName)
        if (nameTokens.any { it in WRITE_HINTS }) return false
        return nameTokens.any { it in READ_ONLY_HINTS }
    }

    fun safeSegment(raw: String, max: Int): String {
        val cleaned = raw.lowercase().replace(SAFE, "_").trim('_')
        return cleaned.take(max).ifBlank { "tool" }
    }

    /** OpenAI tool names are limited; keep enough room for the server namespace. */
    fun exposed(serverName: String, remoteName: String): String =
        PREFIX + safeSegment(serverName, 20) + "__" + safeSegment(remoteName, 36)

    fun isMcpName(name: String): Boolean = name.startsWith(PREFIX)
}

/** UI-only connection status; never persisted. */
data class McpServerStatus(
    val testing: Boolean = false,
    val ok: Boolean? = null,
    val message: String = "",
    val toolCount: Int = 0,
    val latencyMs: Long? = null
)

/** A sanitized endpoint decision produced without throwing on user input. */
data class McpUrlDecision(
    val normalized: String? = null,
    val error: String? = null
) {
    val valid: Boolean get() = normalized != null && error == null
}

object McpRiskHints {
    fun riskLabel(level: RiskLevel): String = when (level) {
        RiskLevel.LOW -> "低风险"
        RiskLevel.MEDIUM -> "中等风险"
        RiskLevel.HIGH -> "需确认"
        RiskLevel.FORBIDDEN -> "禁止"
    }
}
