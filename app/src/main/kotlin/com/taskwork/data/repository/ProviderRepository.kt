package com.taskwork.data.repository

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.core.security.SecretCipher
import com.taskwork.data.local.dao.ProviderDao
import com.taskwork.data.local.entity.ProviderEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ProviderRepository(
    private val dao: ProviderDao,
    private val cipher: SecretCipher
) {

    private val json = Json { ignoreUnknownKeys = true }

    fun observeProviders(): Flow<List<ProviderConfig>> =
        dao.observeAll().map { list -> list.map { it.toConfig(decryptKey = true) } }

    fun observeDefault(): Flow<ProviderConfig?> =
        dao.observeDefault().map { it?.toConfig(decryptKey = true) }

    suspend fun getProvider(id: Long): ProviderConfig? = dao.getById(id)?.toConfig(decryptKey = true)

    suspend fun count(): Int = dao.count()

    /**
     * Inserts or updates a provider.
     *
     * Two invariants the original implementation broke:
     *  - a non-null [ProviderConfig.apiKey] is encrypted and stored; a null apiKey keeps the
     *    existing secret on update;
     *  - `isDefault` is owned by [setDefault], never by the edit form. Editing a provider used
     *    to silently clear the default flag because the form rebuilt the config with the
     *    data-class default `isDefault = false`.
     */
    suspend fun save(config: ProviderConfig): Long {
        val now = System.currentTimeMillis()
        val existing = if (config.id != 0L) dao.getById(config.id) else null
        val encrypted = when {
            config.apiKey != null -> if (config.apiKey.isEmpty()) null else cipher.encrypt(config.apiKey)
            existing != null -> existing.encryptedApiKey
            else -> null
        }
        val keepDefault = existing?.isDefault ?: config.isDefault

        val entity = ProviderEntity(
            id = config.id,
            name = config.name,
            type = config.type.name,
            baseUrl = config.baseUrl,
            modelName = config.modelName,
            supportsVision = config.capabilities.supportsVision,
            supportsToolCalling = config.capabilities.supportsToolCalling,
            supportsStructuredOutput = config.capabilities.supportsStructuredOutput,
            supportsStreaming = config.capabilities.supportsStreaming,
            maxImageSize = config.capabilities.maxImageSize,
            contextWindow = config.capabilities.contextWindow,
            encryptedApiKey = encrypted,
            isDefault = keepDefault,
            createdAt = existing?.createdAt
                ?: config.createdAt.takeIf { it > 0L }
                ?: now,
            updatedAt = now,
            protocol = config.protocol.name,
            customHeadersJson = encodeHeaders(config.customHeaders)?.let { cipher.encrypt(it) }.orEmpty()
        )

        val savedId = if (config.id == 0L) dao.insert(entity) else {
            dao.update(entity)
            config.id
        }
        // Exactly one default should exist whenever at least one provider does.
        if (dao.getDefault() == null) setDefault(savedId)
        return savedId
    }

    suspend fun setDefault(id: Long) {
        dao.clearDefault()
        dao.markDefault(id)
    }

    /**
     * Deleting the default provider promotes the most recently updated survivor, so the app
     * never ends up with zero defaults after a delete.
     */
    suspend fun delete(id: Long) {
        dao.deleteById(id)
        if (dao.getDefault() == null) {
            dao.getAll().firstOrNull()?.let { setDefault(it.id) }
        }
    }

    private fun ProviderEntity.toConfig(decryptKey: Boolean): ProviderConfig {
        val vendor = ProviderType.fromName(type)
        val storedProtocol = ProviderProtocol.fromName(protocol)
            ?: vendor.legacyProtocol(baseUrl)
        return ProviderConfig(
            id = id,
            name = name,
            type = vendor,
            baseUrl = baseUrl,
            modelName = modelName,
            capabilities = ModelCapabilities(
                supportsVision = supportsVision,
                supportsToolCalling = supportsToolCalling,
                supportsStructuredOutput = supportsStructuredOutput,
                supportsStreaming = supportsStreaming,
                maxImageSize = maxImageSize,
                contextWindow = contextWindow
            ),
            apiKey = if (decryptKey) encryptedApiKey?.let { cipher.decrypt(it) } else null,
            isDefault = isDefault,
            createdAt = createdAt,
            updatedAt = updatedAt,
            protocol = storedProtocol,
            customHeaders = decodeHeaders(customHeadersJson)
        )
    }

    private fun encodeHeaders(headers: Map<String, String>): String? {
        val safe = sanitizeHeaders(headers)
        if (safe.isEmpty()) return null
        return buildJsonObject {
            safe.forEach { (name, value) -> put(name, JsonPrimitive(value)) }
        }.toString()
    }

    private fun decodeHeaders(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        // New rows are encrypted with the Keystore-backed cipher. Older/hand-written rows may
        // still be plain JSON, so fall back to the raw value if decryption fails.
        val plain = runCatching { cipher.decrypt(raw) }.getOrNull() ?: raw
        return try {
            json.parseToJsonElement(plain).jsonObject
                .mapNotNull { (name, element) ->
                    val value = runCatching { element.jsonPrimitive.content }.getOrNull()
                    if (value == null) null else name to value
                }
                .toMap()
                .let(::sanitizeHeaders)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    companion object {
        private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")
        private val FORBIDDEN = setOf("host", "content-length", "content-type", "connection", "transfer-encoding")

        /**
         * Header values come from a free-form text field. Reject CR/LF (header injection) and
         * names that would confuse the HTTP stack; silently dropping is safer than crashing.
         */
        fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> =
            headers.entries
                .asSequence()
                .map { it.key.trim() to it.value.trim() }
                .filter { (name, value) ->
                    name.isNotEmpty() &&
                        value.isNotEmpty() &&
                        HEADER_NAME.matches(name) &&
                        name.lowercase() !in FORBIDDEN &&
                        !value.contains('\r') &&
                        !value.contains('\n')
                }
                .distinctBy { it.first.lowercase() }
                .associate { it }
    }
}
