package com.taskwork.backup

import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.McpServerEntity
import com.taskwork.data.local.entity.MessageEntity
import com.taskwork.data.local.entity.ProviderEntity
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.data.local.entity.UsageRecordEntity
import kotlinx.serialization.Serializable

/**
 * Portable, local backup format.
 *
 * Invariants that must never change:
 *  - No API key, decrypted secret, encrypted blob or custom auth header is ever written.
 *  - Nothing in an imported file is executed. It is data only.
 *  - Importing always creates new rows; it never overwrites the user's current data.
 */
@Serializable
data class BackupBundle(
    val schemaVersion: Int = BackupCodec.CURRENT_SCHEMA_VERSION,
    val app: String = BackupCodec.APP_NAME,
    val exportedAt: Long = 0L,
    val conversations: List<BackupConversation> = emptyList(),
    val taskRecords: List<BackupTaskRecord> = emptyList(),
    val usageRecords: List<BackupUsageRecord> = emptyList(),
    val providers: List<BackupProvider> = emptyList(),
    val mcpServers: List<BackupMcpServer> = emptyList(),
    val settings: BackupSettings? = null
) {
    val messageCount: Int get() = conversations.sumOf { it.messages.size }
}

@Serializable
data class BackupConversation(
    val title: String = "",
    val modelName: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** Optional in schema v1 so older backups remain readable. */
    val pinned: Boolean = false,
    val archivedAt: Long? = null,
    val messages: List<BackupMessage> = emptyList()
)

@Serializable
data class BackupMessage(
    /** One of SYSTEM / USER / ASSISTANT / TOOL. Unknown values are dropped on import. */
    val role: String = "",
    val content: String = "",
    val createdAt: Long = 0L
)

@Serializable
data class BackupTaskRecord(
    val title: String = "",
    val taskPrompt: String? = null,
    val status: String = "",
    val actionCount: Int = 0,
    val stepTotal: Int = 0,
    val stepDone: Int = 0,
    val stepRetried: Int = 0,
    val stepDegraded: Int = 0,
    val stepFailed: Int = 0,
    val appPackage: String? = null,
    val summary: String? = null,
    val diagnosisLocation: String? = null,
    val diagnosisDetail: String? = null,
    val diagnosisSteps: String? = null,
    val totalTokens: Int = 0,
    val createdAt: Long = 0L,
    val finishedAt: Long? = null
)

@Serializable
data class BackupUsageRecord(
    val providerName: String = "",
    val modelName: String = "",
    val source: String = "",
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val costUsd: Double = 0.0,
    val createdAt: Long = 0L
)

/** Provider metadata only. The API key is intentionally absent from this format. */
@Serializable
data class BackupProvider(
    val name: String = "",
    val type: String = "",
    val baseUrl: String = "",
    val modelName: String = "",
    val supportsVision: Boolean = false,
    val supportsToolCalling: Boolean = false,
    val supportsStructuredOutput: Boolean = false,
    val supportsStreaming: Boolean = false,
    val maxImageSize: Int? = null,
    val contextWindow: Int? = null,
    val protocol: String = "",
    val isDefault: Boolean = false
)

/** MCP server metadata only. Auth headers are intentionally absent from this format. */
@Serializable
data class BackupMcpServer(
    val name: String = "",
    val displayName: String = "",
    val endpointUrl: String = "",
    val enabled: Boolean = false,
    val readOnly: Boolean = true,
    val requireConfirmation: Boolean = true,
    val timeoutMs: Long = 30_000L,
    val maxResponseBytes: Int = 64 * 1024,
    val allowAllTools: Boolean = true,
    val allowedToolsJson: String = "[]",
    val templateKey: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class BackupSettings(
    val maxActions: Int? = null,
    val maxApiRequests: Int? = null,
    val screenshotMode: String? = null,
    val highRiskApprovalEnabled: Boolean? = null,
    val customSystemPrompt: String? = null,
    val agentToolMode: String? = null,
    val localOcrEnabled: Boolean? = null,
    val voiceInputMode: String? = null,
    val autoSpeakReplies: Boolean? = null
)

/** Pure entity -> DTO mapping, kept free of Android/Room runtime so it is unit-testable. */
object BackupMapper {

    fun conversation(entity: ConversationEntity, messages: List<MessageEntity>): BackupConversation =
        BackupConversation(
            title = entity.title,
            modelName = entity.modelName.orEmpty(),
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            pinned = entity.pinned,
            archivedAt = entity.archivedAt,
            messages = messages.map { message ->
                BackupMessage(
                    role = message.role,
                    content = message.content,
                    createdAt = message.createdAt
                )
            }
        )

    fun taskRecord(entity: TaskRecordEntity): BackupTaskRecord = BackupTaskRecord(
        title = entity.title,
        taskPrompt = entity.taskPrompt,
        status = entity.status,
        actionCount = entity.actionCount,
        stepTotal = entity.stepTotal,
        stepDone = entity.stepDone,
        stepRetried = entity.stepRetried,
        stepDegraded = entity.stepDegraded,
        stepFailed = entity.stepFailed,
        appPackage = entity.appPackage,
        summary = entity.summary,
        diagnosisLocation = entity.diagnosisLocation,
        diagnosisDetail = entity.diagnosisDetail,
        diagnosisSteps = entity.diagnosisSteps,
        totalTokens = entity.totalTokens,
        createdAt = entity.createdAt,
        finishedAt = entity.finishedAt
    )

    fun usageRecord(entity: UsageRecordEntity): BackupUsageRecord = BackupUsageRecord(
        providerName = entity.providerName,
        modelName = entity.modelName,
        source = entity.source,
        promptTokens = entity.promptTokens,
        completionTokens = entity.completionTokens,
        totalTokens = entity.totalTokens,
        costUsd = entity.costUsd,
        createdAt = entity.createdAt
    )

    /**
     * Note the omitted fields: [ProviderEntity.encryptedApiKey] and
     * [ProviderEntity.customHeadersJson] never enter the backup object.
     */
    fun provider(entity: ProviderEntity): BackupProvider = BackupProvider(
        name = entity.name,
        type = entity.type,
        baseUrl = entity.baseUrl,
        modelName = entity.modelName,
        supportsVision = entity.supportsVision,
        supportsToolCalling = entity.supportsToolCalling,
        supportsStructuredOutput = entity.supportsStructuredOutput,
        supportsStreaming = entity.supportsStreaming,
        maxImageSize = entity.maxImageSize,
        contextWindow = entity.contextWindow,
        protocol = entity.protocol,
        isDefault = entity.isDefault
    )

    /**
     * Note the omitted field: [McpServerEntity.encryptedHeaders] never enters the backup.
     */
    fun mcpServer(entity: McpServerEntity): BackupMcpServer = BackupMcpServer(
        name = entity.name,
        displayName = entity.displayName,
        endpointUrl = entity.endpointUrl,
        enabled = entity.enabled,
        readOnly = entity.readOnly,
        requireConfirmation = entity.requireConfirmation,
        timeoutMs = entity.timeoutMs,
        maxResponseBytes = entity.maxResponseBytes,
        allowAllTools = entity.allowAllTools,
        allowedToolsJson = entity.allowedToolsJson,
        templateKey = entity.templateKey,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt
    )
}
