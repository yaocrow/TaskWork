package com.taskwork.backup

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class BackupValidationException(message: String) : IllegalArgumentException(message)

data class DecodedBackup(
    val bundle: BackupBundle,
    val warnings: List<String> = emptyList()
)

/**
 * Pure JSON/Markdown codec. Every limit here exists to keep a hostile or corrupted file from
 * exhausting memory or producing an unusable database.
 */
class BackupCodec(
    private val json: Json = defaultJson
) {

    fun encode(bundle: BackupBundle): String {
        val normalized = normalize(bundle, strictCounts = true).bundle
        return json.encodeToString(BackupBundle.serializer(), normalized)
    }

    fun decode(text: String, byteSize: Long = text.encodeToByteArray().size.toLong()): DecodedBackup {
        if (byteSize > MAX_IMPORT_BYTES) {
            throw BackupValidationException(
                "备份文件过大（${formatMiB(byteSize)} MiB），上限为 ${MAX_IMPORT_BYTES / 1024 / 1024} MiB"
            )
        }
        val cleaned = text.removePrefix("\uFEFF")
        if (cleaned.isBlank()) throw BackupValidationException("备份文件是空的")
        val parsed = try {
            json.decodeFromString(BackupBundle.serializer(), cleaned)
        } catch (e: SerializationException) {
            throw BackupValidationException("备份文件不是有效的 TaskWork JSON：${e.message ?: "无法解析"}")
        } catch (e: IllegalArgumentException) {
            throw BackupValidationException("备份文件不是有效的 TaskWork JSON：${e.message ?: "无法解析"}")
        }
        if (!parsed.app.equals(APP_NAME, ignoreCase = true)) {
            throw BackupValidationException("这不是 TaskWork 备份文件（app=${parsed.app.take(40)}）")
        }
        if (parsed.schemaVersion != CURRENT_SCHEMA_VERSION) {
            val hint = if (parsed.schemaVersion > CURRENT_SCHEMA_VERSION) {
                "备份来自更新版本的 TaskWork，请先升级应用"
            } else {
                "当前版本只支持 schemaVersion=$CURRENT_SCHEMA_VERSION"
            }
            throw BackupValidationException("不支持的备份版本 ${parsed.schemaVersion}：$hint")
        }
        return normalize(parsed, strictCounts = true)
    }

    /** Re-applies every safety limit to a bundle that did not come from [decode]. */
    fun normalizeForImport(bundle: BackupBundle): DecodedBackup = normalize(bundle, strictCounts = true)

    /** Human-readable Markdown export of every conversation in the bundle. */
    fun renderMarkdown(
        bundle: BackupBundle,
        zoneId: ZoneId = ZoneId.systemDefault(),
        now: Long = System.currentTimeMillis()
    ): String {
        val normalized = normalize(bundle, strictCounts = true).bundle
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA).withZone(zoneId)
        fun time(value: Long): String =
            if (value > 0L) formatter.format(Instant.ofEpochMilli(value)) else "未知"

        return buildString {
            appendLine("# TaskWork 会话导出")
            appendLine()
            appendLine("- 导出时间：${formatter.format(Instant.ofEpochMilli(now))}")
            appendLine("- 会话数量：${normalized.conversations.size}")
            appendLine("- 消息数量：${normalized.messageCount}")
            appendLine()
            appendLine("> 本文件由 TaskWork 在本机生成，只包含会话文字；不包含 API Key、鉴权头或截图。")
            appendLine()
            if (normalized.conversations.isEmpty()) {
                appendLine("_没有可导出的会话。_")
                return@buildString
            }
            normalized.conversations.forEachIndexed { index, conversation ->
                appendLine("---")
                appendLine()
                appendLine("## ${index + 1}. ${escapeHeading(conversation.title)}")
                appendLine()
                if (conversation.modelName.isNotBlank()) {
                    appendLine("- 模型：${conversation.modelName}")
                }
                appendLine("- 创建时间：${time(conversation.createdAt)}")
                appendLine("- 最近更新：${time(conversation.updatedAt)}")
                appendLine("- 消息数量：${conversation.messages.size}")
                appendLine()
                conversation.messages.forEach { message ->
                    appendLine("### ${roleLabel(message.role)} · ${time(message.createdAt)}")
                    appendLine()
                    appendLine(message.content)
                    appendLine()
                }
            }
        }
    }

    private fun roleLabel(role: String): String = when (role.uppercase(Locale.ROOT)) {
        "USER" -> "用户"
        "ASSISTANT" -> "助手"
        "SYSTEM" -> "系统"
        "TOOL" -> "工具"
        else -> "消息"
    }

    private fun escapeHeading(value: String): String =
        value.replace("\n", " ").replace("\r", " ").take(MAX_TITLE_CHARS)

    private fun normalize(bundle: BackupBundle, strictCounts: Boolean): DecodedBackup {
        val warnings = mutableListOf<String>()

        if (strictCounts && bundle.conversations.size > MAX_CONVERSATIONS) {
            throw BackupValidationException(
                "会话数量超过上限（${bundle.conversations.size} > $MAX_CONVERSATIONS）"
            )
        }
        if (strictCounts && bundle.taskRecords.size > MAX_RECORDS) {
            throw BackupValidationException("任务记录数量超过上限（$MAX_RECORDS）")
        }
        if (strictCounts && bundle.usageRecords.size > MAX_RECORDS) {
            throw BackupValidationException("用量记录数量超过上限（$MAX_RECORDS）")
        }
        if (strictCounts && bundle.providers.size > MAX_PROVIDERS) {
            throw BackupValidationException("Provider 数量超过上限（$MAX_PROVIDERS）")
        }
        if (strictCounts && bundle.mcpServers.size > MAX_MCP_SERVERS) {
            throw BackupValidationException("MCP 服务器数量超过上限（$MAX_MCP_SERVERS）")
        }

        var totalMessages = 0
        var droppedRoles = 0
        var truncatedMessages = 0

        val conversations = bundle.conversations.map { conversation ->
            if (strictCounts && conversation.messages.size > MAX_MESSAGES_PER_CONVERSATION) {
                throw BackupValidationException(
                    "单个会话的消息数超过上限（${conversation.messages.size} > $MAX_MESSAGES_PER_CONVERSATION）"
                )
            }
            totalMessages += conversation.messages.size
            if (strictCounts && totalMessages > MAX_MESSAGES_TOTAL) {
                throw BackupValidationException("消息总数超过上限（$MAX_MESSAGES_TOTAL）")
            }
            val messages = conversation.messages.mapNotNull { message ->
                val role = message.role.trim().uppercase(Locale.ROOT)
                if (role !in ALLOWED_ROLES) {
                    droppedRoles++
                    return@mapNotNull null
                }
                val content = sanitize(message.content)
                if (content.length > MAX_MESSAGE_CHARS) truncatedMessages++
                BackupMessage(
                    role = role,
                    content = content.take(MAX_MESSAGE_CHARS),
                    createdAt = message.createdAt.coerceAtLeast(0L)
                )
            }
            BackupConversation(
                title = sanitize(conversation.title).take(MAX_TITLE_CHARS).ifBlank { "未命名会话" },
                modelName = sanitize(conversation.modelName).take(MAX_MODEL_CHARS),
                createdAt = conversation.createdAt.coerceAtLeast(0L),
                updatedAt = conversation.updatedAt.coerceAtLeast(conversation.createdAt.coerceAtLeast(0L)),
                pinned = conversation.pinned,
                archivedAt = conversation.archivedAt?.takeIf { it > 0L },
                messages = messages
            )
        }
        if (droppedRoles > 0) warnings += "已忽略 $droppedRoles 条角色无效的消息"
        if (truncatedMessages > 0) warnings += "已截断 $truncatedMessages 条超长消息（单条上限 ${MAX_MESSAGE_CHARS} 字）"

        val taskRecords = bundle.taskRecords.map { record ->
            BackupTaskRecord(
                title = sanitize(record.title).take(MAX_TITLE_CHARS).ifBlank { "未命名任务" },
                taskPrompt = record.taskPrompt?.let { sanitize(it).take(MAX_MESSAGE_CHARS) },
                status = normalizeStatus(record.status),
                actionCount = record.actionCount.coerceIn(0, 100_000),
                stepTotal = record.stepTotal.coerceIn(0, 100_000),
                stepDone = record.stepDone.coerceIn(0, 100_000),
                stepRetried = record.stepRetried.coerceIn(0, 100_000),
                stepDegraded = record.stepDegraded.coerceIn(0, 100_000),
                stepFailed = record.stepFailed.coerceIn(0, 100_000),
                appPackage = record.appPackage?.let { sanitize(it).take(MAX_PACKAGE_CHARS) },
                summary = record.summary?.let { sanitize(it).take(MAX_SUMMARY_CHARS) },
                diagnosisLocation = record.diagnosisLocation?.let {
                    sanitize(it).take(MAX_SUMMARY_CHARS)
                },
                diagnosisDetail = record.diagnosisDetail?.let {
                    sanitize(it).take(MAX_SUMMARY_CHARS)
                },
                diagnosisSteps = record.diagnosisSteps?.let {
                    sanitize(it).take(MAX_SUMMARY_CHARS)
                },
                totalTokens = record.totalTokens.coerceIn(0, 100_000_000),
                createdAt = record.createdAt.coerceAtLeast(0L),
                finishedAt = record.finishedAt?.coerceAtLeast(0L)
            )
        }

        val usageRecords = bundle.usageRecords.map { record ->
            BackupUsageRecord(
                providerName = sanitize(record.providerName).take(MAX_NAME_CHARS).ifBlank { "未命名 Provider" },
                modelName = sanitize(record.modelName).take(MAX_MODEL_CHARS),
                source = sanitize(record.source).take(MAX_NAME_CHARS).ifBlank { "chat" },
                promptTokens = record.promptTokens.coerceIn(0, 100_000_000),
                completionTokens = record.completionTokens.coerceIn(0, 100_000_000),
                totalTokens = record.totalTokens.coerceIn(0, 200_000_000),
                costUsd = if (record.costUsd.isFinite()) record.costUsd.coerceIn(0.0, 1_000_000.0) else 0.0,
                createdAt = record.createdAt.coerceAtLeast(0L)
            )
        }

        var droppedProviders = 0
        val providers = bundle.providers.mapNotNull { provider ->
            val baseUrl = sanitize(provider.baseUrl).take(MAX_URL_CHARS)
            if (!isHttpUrl(baseUrl)) {
                droppedProviders++
                return@mapNotNull null
            }
            BackupProvider(
                name = sanitize(provider.name).take(MAX_NAME_CHARS).ifBlank { "导入的 Provider" },
                type = sanitize(provider.type).take(MAX_NAME_CHARS),
                baseUrl = baseUrl,
                modelName = sanitize(provider.modelName).take(MAX_MODEL_CHARS),
                supportsVision = provider.supportsVision,
                supportsToolCalling = provider.supportsToolCalling,
                supportsStructuredOutput = provider.supportsStructuredOutput,
                supportsStreaming = provider.supportsStreaming,
                maxImageSize = provider.maxImageSize?.coerceIn(1, 100_000_000),
                contextWindow = provider.contextWindow?.coerceIn(1, 100_000_000),
                protocol = sanitize(provider.protocol).take(MAX_NAME_CHARS),
                isDefault = provider.isDefault
            )
        }
        if (droppedProviders > 0) warnings += "已忽略 $droppedProviders 个地址无效的 Provider"

        var droppedMcp = 0
        val mcpServers = bundle.mcpServers.mapNotNull { server ->
            val endpoint = sanitize(server.endpointUrl).take(MAX_URL_CHARS)
            if (!isHttpsUrl(endpoint)) {
                droppedMcp++
                return@mapNotNull null
            }
            BackupMcpServer(
                name = sanitize(server.name).take(MAX_NAME_CHARS).ifBlank { "imported-server" },
                displayName = sanitize(server.displayName).take(MAX_NAME_CHARS).ifBlank { "导入的 MCP 服务器" },
                endpointUrl = endpoint,
                enabled = false,
                readOnly = server.readOnly,
                requireConfirmation = true,
                timeoutMs = server.timeoutMs.coerceIn(1_000L, 300_000L),
                maxResponseBytes = server.maxResponseBytes.coerceIn(1_024, 4 * 1024 * 1024),
                allowAllTools = server.allowAllTools,
                allowedToolsJson = sanitize(server.allowedToolsJson).take(MAX_JSON_CHARS),
                templateKey = sanitize(server.templateKey).take(MAX_NAME_CHARS),
                createdAt = server.createdAt.coerceAtLeast(0L),
                updatedAt = server.updatedAt.coerceAtLeast(0L)
            )
        }
        if (droppedMcp > 0) warnings += "已忽略 $droppedMcp 个地址无效的 MCP 服务器"

        val settings = bundle.settings?.let { value ->
            BackupSettings(
                maxActions = value.maxActions?.coerceIn(1, MAX_BUDGET),
                maxApiRequests = value.maxApiRequests?.coerceIn(1, MAX_BUDGET),
                screenshotMode = value.screenshotMode?.let { sanitize(it).take(MAX_NAME_CHARS) },
                highRiskApprovalEnabled = value.highRiskApprovalEnabled,
                customSystemPrompt = value.customSystemPrompt?.let {
                    sanitize(it).take(MAX_SYSTEM_PROMPT_CHARS)
                },
                agentToolMode = value.agentToolMode?.let { sanitize(it).take(MAX_NAME_CHARS) },
                localOcrEnabled = value.localOcrEnabled,
                voiceInputMode = value.voiceInputMode?.let { sanitize(it).take(MAX_NAME_CHARS) },
                autoSpeakReplies = value.autoSpeakReplies
            )
        }

        return DecodedBackup(
            bundle = BackupBundle(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                app = APP_NAME,
                exportedAt = bundle.exportedAt.coerceAtLeast(0L),
                conversations = conversations,
                taskRecords = taskRecords,
                usageRecords = usageRecords,
                providers = providers,
                mcpServers = mcpServers,
                settings = settings
            ),
            warnings = warnings
        )
    }

    private fun normalizeStatus(raw: String): String {
        val status = raw.trim().uppercase(Locale.ROOT)
        return if (status in KNOWN_TASK_STATUSES && status != "RUNNING") status else "INTERRUPTED"
    }

    /** Keeps printable text, normalises line endings and removes NUL/control bytes. */
    private fun sanitize(value: String): String {
        if (value.isEmpty()) return ""
        val builder = StringBuilder(value.length)
        value.forEach { ch ->
            when {
                ch == '\n' || ch == '\t' -> builder.append(ch)
                ch == '\r' -> builder.append('\n')
                ch.code < 0x20 || ch.code == 0x7F -> Unit
                else -> builder.append(ch)
            }
        }
        return builder.toString()
    }

    private fun isHttpUrl(value: String): Boolean {
        val lower = value.lowercase(Locale.ROOT)
        return (lower.startsWith("http://") || lower.startsWith("https://")) &&
            value.length > "https://".length &&
            !value.contains(' ') &&
            !value.substringAfter("://").startsWith("/")
    }

    private fun isHttpsUrl(value: String): Boolean =
        value.lowercase(Locale.ROOT).startsWith("https://") && isHttpUrl(value)

    private fun formatMiB(bytes: Long): String = String.format(Locale.ROOT, "%.1f", bytes / 1024.0 / 1024.0)

    companion object {
        const val APP_NAME = "TaskWork"
        const val CURRENT_SCHEMA_VERSION = 1

        const val MAX_IMPORT_BYTES = 32L * 1024 * 1024
        const val MAX_CONVERSATIONS = 2_000
        const val MAX_MESSAGES_PER_CONVERSATION = 5_000
        const val MAX_MESSAGES_TOTAL = 50_000
        const val MAX_MESSAGE_CHARS = 200_000
        const val MAX_TITLE_CHARS = 500
        const val MAX_NAME_CHARS = 120
        const val MAX_MODEL_CHARS = 200
        const val MAX_PACKAGE_CHARS = 200
        const val MAX_SUMMARY_CHARS = 5_000
        const val MAX_URL_CHARS = 2_048
        const val MAX_JSON_CHARS = 32_768
        const val MAX_SYSTEM_PROMPT_CHARS = 8_000
        const val MAX_RECORDS = 100_000
        const val MAX_PROVIDERS = 200
        const val MAX_MCP_SERVERS = 200
        const val MAX_BUDGET = 500

        private val ALLOWED_ROLES = setOf("SYSTEM", "USER", "ASSISTANT", "TOOL")
        private val KNOWN_TASK_STATUSES =
            setOf("RUNNING", "COMPLETED", "NOT_FOUND", "FAILED", "CANCELLED", "TIMEOUT", "INTERRUPTED")

        val defaultJson: Json = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}


