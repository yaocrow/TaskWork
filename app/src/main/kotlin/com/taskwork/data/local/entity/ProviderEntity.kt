package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Vendor preset name (OPENAI, ANTHROPIC, GEMINI, ...). */
    val type: String,
    val baseUrl: String,
    val modelName: String,
    val supportsVision: Boolean = false,
    val supportsToolCalling: Boolean = false,
    val supportsStructuredOutput: Boolean = false,
    val supportsStreaming: Boolean = false,
    val maxImageSize: Int? = null,
    val contextWindow: Int? = null,
    /** Keystore-encrypted Base64 payload. Never stores the plaintext key. */
    val encryptedApiKey: String? = null,
    val isDefault: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** Wire protocol name. Empty on v1 rows; the repository then derives it from [type]. */
    val protocol: String = "",
    /** Keystore-encrypted JSON object of extra HTTP headers. Empty string means none. */
    val customHeadersJson: String = ""
)
