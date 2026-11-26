package com.taskwork.backup

import androidx.room.withTransaction
import com.taskwork.agent.AgentToolMode
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.data.local.AppDatabase
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.McpServerEntity
import com.taskwork.data.local.entity.MessageEntity
import com.taskwork.data.local.entity.ProviderEntity
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.data.local.entity.UsageRecordEntity
import com.taskwork.data.repository.SettingsRepository
import com.taskwork.data.repository.UsageSource
import com.taskwork.voice.VoiceInputMode
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import java.util.Locale

data class BackupExport(
    val content: String,
    val conversations: Int,
    val messages: Int
) {
    val byteSize: Int get() = content.toByteArray(Charsets.UTF_8).size
}

data class BackupImportSummary(
    val conversations: Int = 0,
    val messages: Int = 0,
    val taskRecords: Int = 0,
    val usageRecords: Int = 0,
    val providers: Int = 0,
    val mcpServers: Int = 0,
    val skippedProviders: Int = 0,
    val skippedMcpServers: Int = 0,
    val settingsApplied: Boolean = false,
    val warnings: List<String> = emptyList()
) {
    fun toDisplayText(): String {
        val parts = buildList {
            add("会话 $conversations 个")
            add("消息 $messages 条")
            if (taskRecords > 0) add("任务记录 $taskRecords 条")
            if (usageRecords > 0) add("用量记录 $usageRecords 条")
            if (providers > 0) add("Provider $providers 个")
            if (mcpServers > 0) add("MCP 服务器 $mcpServers 个")
            if (settingsApplied) add("设置已恢复")
        }
        return "导入完成：" + parts.joinToString("、")
    }
}

/**
 * Local export/import. All reads and writes stay on the device; there is no network path in
 * this class. Import is additive only: existing rows are never updated or deleted.
 */
class BackupRepository(
    private val database: AppDatabase,
    private val settingsRepository: SettingsRepository,
    private val codec: BackupCodec = BackupCodec()
) {

    suspend fun exportBundle(): BackupBundle {
        val conversationDao = database.conversationDao()
        val conversations = conversationDao.getAllConversations()
        val messagesByConversation = conversationDao.getAllMessages().groupBy { it.conversationId }
        return BackupBundle(
            exportedAt = System.currentTimeMillis(),
            conversations = conversations.map { conversation ->
                BackupMapper.conversation(
                    conversation,
                    messagesByConversation[conversation.id].orEmpty()
                )
            },
            taskRecords = database.taskRecordDao().getAll().map(BackupMapper::taskRecord),
            usageRecords = database.usageDao().getAll().map(BackupMapper::usageRecord),
            providers = database.providerDao().getAll().map(BackupMapper::provider),
            mcpServers = database.mcpServerDao().getAll().map(BackupMapper::mcpServer),
            settings = readSettings()
        )
    }

    suspend fun exportMarkdown(
        zoneId: ZoneId = ZoneId.systemDefault(),
        now: Long = System.currentTimeMillis()
    ): String = codec.renderMarkdown(exportBundle(), zoneId, now)

    /** Encodes a fresh backup and returns the counts shown in the UI. */
    suspend fun exportJsonDocument(): BackupExport {
        val bundle = exportBundle()
        return BackupExport(
            content = codec.encode(bundle),
            conversations = bundle.conversations.size,
            messages = bundle.messageCount
        )
    }

    suspend fun exportMarkdownDocument(
        zoneId: ZoneId = ZoneId.systemDefault(),
        now: Long = System.currentTimeMillis()
    ): BackupExport {
        val bundle = exportBundle()
        return BackupExport(
            content = codec.renderMarkdown(bundle, zoneId, now),
            conversations = bundle.conversations.size,
            messages = bundle.messageCount
        )
    }

    /** Markdown for one conversation, used by the history list's per-row export button. */
    suspend fun exportConversationMarkdown(
        conversationId: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        now: Long = System.currentTimeMillis()
    ): BackupExport? {
        val conversation = database.conversationDao().getConversation(conversationId) ?: return null
        val messages = database.conversationDao().getMessages(conversationId)
        val bundle = BackupBundle(
            exportedAt = now,
            conversations = listOf(BackupMapper.conversation(conversation, messages))
        )
        return BackupExport(
            content = codec.renderMarkdown(bundle, zoneId, now),
            conversations = 1,
            messages = messages.size
        )
    }

    fun decode(text: String, byteSize: Long) = codec.decode(text, byteSize)

    suspend fun importJson(text: String, byteSize: Long = text.toByteArray(Charsets.UTF_8).size.toLong()): BackupImportSummary {
        val decoded = codec.decode(text, byteSize)
        return importBundle(decoded.bundle, decoded.warnings)
    }

    suspend fun importBundle(
        bundle: BackupBundle,
        extraWarnings: List<String> = emptyList()
    ): BackupImportSummary {
        val decoded = codec.normalizeForImport(bundle)
        val normalized = decoded.bundle
        val now = System.currentTimeMillis()
        val warnings = (extraWarnings + decoded.warnings).toMutableList()

        val counts = database.withTransaction {
            var importedConversations = 0
            var importedMessages = 0
            var importedTasks = 0
            var importedUsage = 0
            var importedProviders = 0
            var importedMcp = 0
            var skippedProviders = 0
            var skippedMcp = 0

            // ---- Providers: metadata only, never an API key or custom header. ----
            val providerDao = database.providerDao()
            val providerKeys = providerDao.getAll()
                .mapTo(mutableSetOf()) { providerKey(it.name, it.baseUrl, it.modelName) }
            normalized.providers.forEach { dto ->
                val key = providerKey(dto.name, dto.baseUrl, dto.modelName)
                if (!providerKeys.add(key)) {
                    skippedProviders++
                    return@forEach
                }
                val vendor = ProviderType.fromName(dto.type)
                val protocol = ProviderProtocol.fromName(dto.protocol) ?: vendor.protocol
                val baseUrl = dto.baseUrl.ifBlank { vendor.suggestedBaseUrl }
                providerDao.insert(
                    ProviderEntity(
                        name = dto.name,
                        type = vendor.name,
                        baseUrl = baseUrl,
                        modelName = dto.modelName,
                        supportsVision = dto.supportsVision,
                        supportsToolCalling = dto.supportsToolCalling,
                        supportsStructuredOutput = dto.supportsStructuredOutput,
                        supportsStreaming = dto.supportsStreaming,
                        maxImageSize = dto.maxImageSize,
                        contextWindow = dto.contextWindow,
                        encryptedApiKey = null,
                        isDefault = false,
                        createdAt = now,
                        updatedAt = now,
                        protocol = protocol.name,
                        customHeadersJson = ""
                    )
                )
                importedProviders++
            }
            if (providerDao.getDefault() == null) {
                providerDao.getAll().firstOrNull()?.let { providerDao.markDefault(it.id) }
            }

            // ---- MCP servers: imported disabled and without auth headers. ----
            val mcpDao = database.mcpServerDao()
            val endpoints = mcpDao.getAll().mapTo(mutableSetOf()) { it.endpointUrl.trim().lowercase(Locale.ROOT) }
            normalized.mcpServers.forEach { dto ->
                val endpoint = dto.endpointUrl.trim().lowercase(Locale.ROOT)
                if (!endpoints.add(endpoint)) {
                    skippedMcp++
                    return@forEach
                }
                mcpDao.insert(
                    McpServerEntity(
                        name = dto.name,
                        displayName = dto.displayName,
                        endpointUrl = dto.endpointUrl.trim(),
                        enabled = false,
                        readOnly = dto.readOnly,
                        requireConfirmation = true,
                        timeoutMs = dto.timeoutMs,
                        maxResponseBytes = dto.maxResponseBytes,
                        allowAllTools = dto.allowAllTools,
                        allowedToolsJson = dto.allowedToolsJson,
                        encryptedHeaders = "",
                        discoveredToolsJson = "[]",
                        templateKey = dto.templateKey,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                importedMcp++
            }

            // ---- Conversations and messages always get fresh primary keys. ----
            val conversationDao = database.conversationDao()
            normalized.conversations.forEach { dto ->
                val created = dto.createdAt.takeIf { it > 0L } ?: now
                val newId = conversationDao.insertConversation(
                    ConversationEntity(
                        title = dto.title,
                        providerId = null,
                        modelName = dto.modelName.ifBlank { null },
                        createdAt = created,
                        updatedAt = dto.updatedAt.coerceAtLeast(created),
                        pinned = dto.pinned,
                        archivedAt = dto.archivedAt?.takeIf { it > 0L }
                    )
                )
                importedConversations++
                dto.messages.forEachIndexed { index, message ->
                    conversationDao.insertMessage(
                        MessageEntity(
                            conversationId = newId,
                            role = message.role,
                            content = message.content,
                            createdAt = message.createdAt.takeIf { it > 0L } ?: (created + index)
                        )
                    )
                    importedMessages++
                }
            }

            // ---- Task history. RUNNING was already converted to INTERRUPTED by the codec. ----
            normalized.taskRecords.forEach { dto ->
                database.taskRecordDao().insert(
                    TaskRecordEntity(
                        title = dto.title,
                        taskPrompt = dto.taskPrompt,
                        status = dto.status,
                        actionCount = dto.actionCount,
                        stepTotal = dto.stepTotal,
                        stepDone = dto.stepDone,
                        stepRetried = dto.stepRetried,
                        stepDegraded = dto.stepDegraded,
                        stepFailed = dto.stepFailed,
                        appPackage = dto.appPackage,
                        summary = dto.summary,
                        diagnosisLocation = dto.diagnosisLocation,
                        diagnosisDetail = dto.diagnosisDetail,
                        diagnosisSteps = dto.diagnosisSteps,
                        totalTokens = dto.totalTokens,
                        createdAt = dto.createdAt.takeIf { it > 0L } ?: now,
                        finishedAt = dto.finishedAt
                    )
                )
                importedTasks++
            }

            // ---- Token usage history (counts only; never prompts). ----
            normalized.usageRecords.forEach { dto ->
                database.usageDao().insert(
                    UsageRecordEntity(
                        providerName = dto.providerName,
                        modelName = dto.modelName,
                        source = when (dto.source) {
                            UsageSource.PHONE -> UsageSource.PHONE
                            else -> UsageSource.CHAT
                        },
                        promptTokens = dto.promptTokens,
                        completionTokens = dto.completionTokens,
                        totalTokens = dto.totalTokens,
                        costUsd = dto.costUsd,
                        createdAt = dto.createdAt.takeIf { it > 0L } ?: now
                    )
                )
                importedUsage++
            }

            ImportCounts(
                conversations = importedConversations,
                messages = importedMessages,
                taskRecords = importedTasks,
                usageRecords = importedUsage,
                providers = importedProviders,
                mcpServers = importedMcp,
                skippedProviders = skippedProviders,
                skippedMcpServers = skippedMcp
            )
        }

        if (counts.skippedProviders > 0) {
            warnings += "已跳过 ${counts.skippedProviders} 个重复的 Provider"
        }
        if (counts.skippedMcpServers > 0) {
            warnings += "已跳过 ${counts.skippedMcpServers} 个重复的 MCP 服务器"
        }
        if (counts.providers > 0) {
            warnings += "Provider 只恢复了名称与地址，请重新填写 API Key"
        }
        if (counts.mcpServers > 0) {
            warnings += "MCP 服务器默认停用，请核对地址并重新填写鉴权头后再启用"
        }

        val settingsApplied = applySettings(normalized.settings)
        if (settingsApplied && normalized.settings?.let {
                it.screenshotMode != null || it.highRiskApprovalEnabled != null
            } == true
        ) {
            warnings += "为安全起见，截图上传与高风险确认开关不会随备份修改，请按当前设备需要手动设置"
        }

        return BackupImportSummary(
            conversations = counts.conversations,
            messages = counts.messages,
            taskRecords = counts.taskRecords,
            usageRecords = counts.usageRecords,
            providers = counts.providers,
            mcpServers = counts.mcpServers,
            skippedProviders = counts.skippedProviders,
            skippedMcpServers = counts.skippedMcpServers,
            settingsApplied = settingsApplied,
            warnings = warnings
        )
    }

    private suspend fun readSettings(): BackupSettings = BackupSettings(
        maxActions = settingsRepository.maxActions.first(),
        maxApiRequests = settingsRepository.maxApiRequests.first(),
        screenshotMode = settingsRepository.screenshotMode.first().name,
        highRiskApprovalEnabled = settingsRepository.highRiskApprovalEnabled.first(),
        customSystemPrompt = settingsRepository.customSystemPrompt.first(),
        agentToolMode = settingsRepository.agentToolMode.first().name,
        localOcrEnabled = settingsRepository.localOcrEnabled.first(),
        voiceInputMode = settingsRepository.voiceInputMode.first().name,
        autoSpeakReplies = settingsRepository.autoSpeakReplies.first()
    )

    private suspend fun applySettings(settings: BackupSettings?): Boolean {
        if (settings == null) return false
        settings.maxActions?.let { settingsRepository.setMaxActions(it) }
        settings.maxApiRequests?.let { settingsRepository.setMaxApiRequests(it) }
        // Deliberately not restored: screenshot upload and interactive high-risk approval.
        // A backup file must never be able to silently loosen a privacy or safety switch.
        settings.customSystemPrompt?.let { settingsRepository.setCustomSystemPrompt(it) }
        settings.agentToolMode?.let {
            settingsRepository.setAgentToolMode(AgentToolMode.fromName(it))
        }
        settings.localOcrEnabled?.let { settingsRepository.setLocalOcrEnabled(it) }
        settings.voiceInputMode?.let {
            settingsRepository.setVoiceInputMode(VoiceInputMode.fromName(it))
        }
        settings.autoSpeakReplies?.let { settingsRepository.setAutoSpeakReplies(it) }
        return true
    }

    private fun providerKey(name: String, baseUrl: String, modelName: String): String =
        listOf(name.trim().lowercase(Locale.ROOT), baseUrl.trim().trimEnd('/').lowercase(Locale.ROOT), modelName.trim())
            .joinToString("|")

    private data class ImportCounts(
        val conversations: Int,
        val messages: Int,
        val taskRecords: Int,
        val usageRecords: Int,
        val providers: Int,
        val mcpServers: Int,
        val skippedProviders: Int,
        val skippedMcpServers: Int
    )
}




