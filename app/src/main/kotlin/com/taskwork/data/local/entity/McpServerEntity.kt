package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persisted MCP server configuration. Secret header values are AES-GCM encrypted by
 * [com.taskwork.core.security.SecretCipher] before they reach this table.
 */
@Entity(tableName = "mcp_servers")
data class McpServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val displayName: String,
    val endpointUrl: String,
    val enabled: Boolean = false,
    val readOnly: Boolean = true,
    val requireConfirmation: Boolean = true,
    val timeoutMs: Long = 30_000L,
    val maxResponseBytes: Int = 64 * 1024,
    val allowAllTools: Boolean = true,
    val allowedToolsJson: String = "[]",
    val encryptedHeaders: String = "",
    val discoveredToolsJson: String = "[]",
    val templateKey: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)