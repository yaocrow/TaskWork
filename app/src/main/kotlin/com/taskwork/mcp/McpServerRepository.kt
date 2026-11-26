package com.taskwork.mcp

import com.taskwork.core.security.SecretCipher
import com.taskwork.data.local.dao.McpServerDao
import com.taskwork.data.local.entity.McpServerEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

class McpServerRepository(
    private val dao: McpServerDao,
    private val cipher: SecretCipher
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun observeServers(): Flow<List<McpServerConfig>> =
        dao.observeAll().map { rows -> rows.map { it.toConfig(decryptHeaders = false) } }

    suspend fun getAll(): List<McpServerConfig> =
        dao.getAll().map { it.toConfig(decryptHeaders = false) }

    suspend fun getEnabled(): List<McpServerConfig> =
        dao.getEnabled().map { it.toConfig(decryptHeaders = true) }

    /**
     * Loads one server for an actual connection. Header values are decrypted only here and
     * are never placed in the observable UI model.
     */
    suspend fun getServer(id: Long, decryptHeaders: Boolean = true): McpServerConfig? =
        dao.getById(id)?.toConfig(decryptHeaders)

    /**
     * @param headers null keeps the stored encrypted headers on update; an empty map clears
     * them. Secrets are encrypted before the Room write and never included in [McpServerConfig]
     * when [observeServers] is used.
     */
    suspend fun save(config: McpServerConfig, headers: Map<String, String>?): Long {
        val url = McpUrlPolicy.validate(config.endpointUrl)
        require(url.valid) { url.error ?: "服务器地址无效" }
        val display = config.displayName.trim()
        require(display.isNotEmpty()) { "显示名称不能为空" }
        val safeName = McpToolNames.safeSegment(config.name, 24)
        val existing = if (config.id == 0L) null else dao.getById(config.id)
        val now = System.currentTimeMillis()
        val encryptedHeaders = when (headers) {
            null -> existing?.encryptedHeaders.orEmpty()
            else -> encryptHeaders(sanitizeHeaders(headers))
        }
        val normalizedUrl = url.normalized!!
        // Tool schemas belong to one concrete endpoint+account. Reusing them after a URL,
        // namespace or credential change could call the wrong operation with a stale schema.
        val connectionChanged = existing == null ||
            existing.endpointUrl != normalizedUrl ||
            existing.name != safeName ||
            (headers != null && existing.encryptedHeaders != encryptedHeaders)
        val discoveredToolsJson = if (connectionChanged) {
            encodeTools(emptyList())
        } else {
            requireNotNull(existing).discoveredToolsJson
        }
        val entity = McpServerEntity(
            id = config.id,
            name = safeName,
            displayName = display,
            endpointUrl = normalizedUrl,
            enabled = config.enabled,
            readOnly = config.readOnly,
            requireConfirmation = config.requireConfirmation,
            timeoutMs = config.timeoutMs.coerceIn(
                McpServerConfig.MIN_TIMEOUT_MS,
                McpServerConfig.MAX_TIMEOUT_MS
            ),
            maxResponseBytes = config.maxResponseBytes.coerceIn(
                McpServerConfig.MIN_MAX_RESPONSE_BYTES,
                McpServerConfig.MAX_MAX_RESPONSE_BYTES
            ),
            allowAllTools = config.allowAllTools,
            allowedToolsJson = encodeAllowed(config.allowedTools),
            encryptedHeaders = encryptedHeaders,
            discoveredToolsJson = discoveredToolsJson,
            templateKey = config.templateKey,
            createdAt = existing?.createdAt ?: config.createdAt.takeIf { it > 0L } ?: now,
            updatedAt = now
        )
        return if (config.id == 0L) dao.insert(entity) else {
            dao.update(entity)
            config.id
        }
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        val row = dao.getById(id) ?: return
        dao.update(row.copy(enabled = enabled, updatedAt = System.currentTimeMillis()))
    }

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun updateDiscovery(id: Long, tools: List<McpToolDescriptor>) {
        dao.updateDiscoveredTools(id, encodeTools(tools), System.currentTimeMillis())
    }

    private fun McpServerEntity.toConfig(decryptHeaders: Boolean): McpServerConfig =
        McpServerConfig(
            id = id,
            name = name,
            displayName = displayName,
            endpointUrl = endpointUrl,
            enabled = enabled,
            readOnly = readOnly,
            requireConfirmation = requireConfirmation,
            timeoutMs = timeoutMs,
            maxResponseBytes = maxResponseBytes,
            allowAllTools = allowAllTools,
            allowedTools = decodeAllowed(allowedToolsJson),
            templateKey = templateKey,
            headers = if (decryptHeaders) decodeHeaders(encryptedHeaders) else emptyMap(),
            hasStoredHeaders = encryptedHeaders.isNotBlank(),
            cachedTools = decodeTools(discoveredToolsJson),
            createdAt = createdAt,
            updatedAt = updatedAt
        )

    private fun encryptHeaders(headers: Map<String, String>): String {
        if (headers.isEmpty()) return ""
        val plain = buildJsonObject {
            headers.forEach { (name, value) -> put(name, JsonPrimitive(value)) }
        }.toString()
        return cipher.encrypt(plain)
    }

    private fun decodeHeaders(encrypted: String): Map<String, String> {
        if (encrypted.isBlank()) return emptyMap()
        val plain = cipher.decrypt(encrypted) ?: return emptyMap()
        return runCatching {
            json.parseToJsonElement(plain).jsonObject.mapNotNull { (name, element) ->
                val value = (element as? JsonPrimitive)?.content ?: return@mapNotNull null
                name to value
            }.toMap().let(::sanitizeHeaders)
        }.getOrDefault(emptyMap())
    }

    private fun encodeAllowed(names: Set<String>): String =
        buildJsonArray { names.sorted().forEach { add(JsonPrimitive(it)) } }.toString()

    private fun decodeAllowed(raw: String): Set<String> = runCatching {
        (json.parseToJsonElement(raw) as JsonArray).mapNotNull { element ->
            (element as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        }.toSet()
    }.getOrDefault(emptySet())

    private fun encodeTools(tools: List<McpToolDescriptor>): String =
        json.encodeToString(ListSerializer(McpToolDescriptor.serializer()), tools)

    private fun decodeTools(raw: String): List<McpToolDescriptor> = runCatching {
        json.decodeFromString(ListSerializer(McpToolDescriptor.serializer()), raw)
    }.getOrDefault(emptyList())

    companion object {
        private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")
        private val FORBIDDEN_HEADERS = setOf(
            "host", "content-length", "content-type", "connection", "transfer-encoding",
            "accept", "accept-encoding", "mcp-session-id", "mcp-protocol-version"
        )

        fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> =
            headers.entries.asSequence()
                .map { it.key.trim() to it.value.trim() }
                .filter { (name, value) ->
                    name.isNotEmpty() && value.isNotEmpty() &&
                        name.length <= 100 && value.length <= 8_192 &&
                        HEADER_NAME.matches(name) &&
                        name.lowercase() !in FORBIDDEN_HEADERS &&
                        !value.contains('\r') && !value.contains('\n')
                }
                .distinctBy { it.first.lowercase() }
                .take(16)
                .associate { it }
    }
}
