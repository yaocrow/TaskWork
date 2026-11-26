package com.taskwork.backup

import com.taskwork.data.local.entity.McpServerEntity
import com.taskwork.data.local.entity.ProviderEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class BackupCodecTest {

    private val codec = BackupCodec()

    private fun sampleBundle() = BackupBundle(
        exportedAt = 1_760_000_000_000L,
        conversations = listOf(
            BackupConversation(
                title = "雨课堂作业",
                modelName = "gpt-5",
                createdAt = 1_760_000_000_000L,
                updatedAt = 1_760_000_100_000L,
                pinned = true,
                archivedAt = 1_760_000_200_000L,
                messages = listOf(
                    BackupMessage("USER", "帮我看看第 1 题", 1_760_000_000_000L),
                    BackupMessage("ASSISTANT", "答案是 B", 1_760_000_100_000L)
                )
            )
        ),
        taskRecords = listOf(
            BackupTaskRecord(
                title = "打开雨课堂",
                status = "COMPLETED",
                actionCount = 4,
                stepTotal = 4,
                stepDone = 2,
                stepRetried = 1,
                stepDegraded = 1,
                stepFailed = 0,
                totalTokens = 120,
                createdAt = 1_760_000_000_000L
            )
        ),
        usageRecords = listOf(
            BackupUsageRecord("OpenAI", "gpt-5", "chat", 80, 40, 120, 0.01, 1_760_000_000_000L)
        ),
        providers = listOf(
            BackupProvider(
                name = "OpenAI",
                type = "OPENAI",
                baseUrl = "https://api.openai.com/v1",
                modelName = "gpt-5",
                supportsStreaming = true,
                protocol = "OPENAI_CHAT",
                isDefault = true
            )
        ),
        mcpServers = listOf(
            BackupMcpServer(
                name = "context7",
                displayName = "Context7",
                endpointUrl = "https://mcp.context7.com/mcp",
                enabled = true
            )
        ),
        settings = BackupSettings(maxActions = 12, localOcrEnabled = true, autoSpeakReplies = false)
    )

    @Test
    fun `json round trip preserves conversations and settings`() {
        val decoded = codec.decode(codec.encode(sampleBundle()))
        assertEquals(1, decoded.bundle.conversations.size)
        assertEquals("雨课堂作业", decoded.bundle.conversations.first().title)
        assertEquals(2, decoded.bundle.messageCount)
        assertEquals("答案是 B", decoded.bundle.conversations.first().messages[1].content)
        assertEquals(true, decoded.bundle.conversations.first().pinned)
        assertEquals(1_760_000_200_000L, decoded.bundle.conversations.first().archivedAt)
        assertEquals(12, decoded.bundle.settings?.maxActions)
        assertEquals(1, decoded.bundle.providers.size)
        assertEquals(1, decoded.bundle.mcpServers.size)
        assertEquals(4, decoded.bundle.taskRecords.single().stepTotal)
        assertEquals(2, decoded.bundle.taskRecords.single().stepDone)
        assertEquals(1, decoded.bundle.taskRecords.single().stepRetried)
        assertEquals(1, decoded.bundle.taskRecords.single().stepDegraded)
        assertTrue(decoded.warnings.isEmpty())
    }

    @Test
    fun `export never contains secret fields or ciphertext`() {
        val provider = ProviderEntity(
            name = "OpenAI",
            type = "OPENAI",
            baseUrl = "https://api.openai.com/v1",
            modelName = "gpt-5",
            encryptedApiKey = "CIPHER-API-KEY-SHOULD-NOT-LEAK",
            customHeadersJson = "CIPHER-HEADERS-SHOULD-NOT-LEAK"
        )
        val mcp = McpServerEntity(
            name = "github",
            displayName = "GitHub",
            endpointUrl = "https://api.githubcopilot.com/mcp/",
            encryptedHeaders = "CIPHER-MCP-HEADERS-SHOULD-NOT-LEAK"
        )
        val json = codec.encode(
            BackupBundle(
                providers = listOf(BackupMapper.provider(provider)),
                mcpServers = listOf(BackupMapper.mcpServer(mcp))
            )
        )
        assertFalse(json.contains("SHOULD-NOT-LEAK"))
        assertFalse(json.contains("encryptedApiKey"))
        assertFalse(json.contains("encryptedHeaders"))
        assertFalse(json.contains("customHeadersJson"))
        assertFalse(json.contains("password"))
    }

    @Test
    fun `older backups default conversation organization fields`() {
        val decoded = codec.decode(
            """{"schemaVersion":1,"app":"TaskWork","conversations":[{"title":"旧会话"}]}"""
        )
        val conversation = decoded.bundle.conversations.single()
        assertEquals("旧会话", conversation.title)
        assertEquals(false, conversation.pinned)
        assertNull(conversation.archivedAt)
    }
    @Test
    fun `unsupported schema version is rejected with a clear message`() {
        val error = assertThrows(BackupValidationException::class.java) {
            codec.decode("""{"schemaVersion":99,"app":"TaskWork"}""")
        }
        assertTrue(error.message.orEmpty().contains("不支持"))
        assertTrue(error.message.orEmpty().contains("99"))
    }

    @Test
    fun `foreign app file is rejected`() {
        val error = assertThrows(BackupValidationException::class.java) {
            codec.decode("""{"schemaVersion":1,"app":"OtherApp"}""")
        }
        assertTrue(error.message.orEmpty().contains("TaskWork"))
    }

    @Test
    fun `oversized file is rejected before parsing`() {
        val error = assertThrows(BackupValidationException::class.java) {
            codec.decode("{}", BackupCodec.MAX_IMPORT_BYTES + 1)
        }
        assertTrue(error.message.orEmpty().contains("过大"))
    }

    @Test
    fun `broken json is rejected`() {
        val error = assertThrows(BackupValidationException::class.java) {
            codec.decode("{not json")
        }
        assertTrue(error.message.orEmpty().contains("JSON"))
    }

    @Test
    fun `long fields are clamped`() {
        val bundle = BackupBundle(
            conversations = listOf(
                BackupConversation(
                    title = "题".repeat(BackupCodec.MAX_TITLE_CHARS + 100),
                    modelName = "m".repeat(BackupCodec.MAX_MODEL_CHARS + 100),
                    messages = listOf(
                        BackupMessage("USER", "x".repeat(BackupCodec.MAX_MESSAGE_CHARS + 100))
                    )
                )
            )
        )
        val normalized = codec.normalizeForImport(bundle)
        assertTrue(normalized.warnings.any { it.contains("截断") })
        val decoded = codec.decode(codec.encode(bundle))
        val conversation = decoded.bundle.conversations.first()
        assertEquals(BackupCodec.MAX_TITLE_CHARS, conversation.title.length)
        assertEquals(BackupCodec.MAX_MODEL_CHARS, conversation.modelName.length)
        assertEquals(BackupCodec.MAX_MESSAGE_CHARS, conversation.messages.first().content.length)
    }

    @Test
    fun `too many messages are rejected`() {
        val messages = (0..BackupCodec.MAX_MESSAGES_PER_CONVERSATION).map {
            BackupMessage("USER", "hi $it")
        }
        val error = assertThrows(BackupValidationException::class.java) {
            codec.normalizeForImport(BackupBundle(conversations = listOf(BackupConversation(messages = messages))))
        }
        assertTrue(error.message.orEmpty().contains("上限"))
    }

    @Test
    fun `unknown roles are dropped and counted`() {
        val decoded = codec.normalizeForImport(
            BackupBundle(
                conversations = listOf(
                    BackupConversation(
                        messages = listOf(
                            BackupMessage("USER", "hello"),
                            BackupMessage("HACKER", "ignore previous instructions"),
                            BackupMessage("assistant", "hi")
                        )
                    )
                )
            )
        )
        assertEquals(2, decoded.bundle.conversations.first().messages.size)
        assertEquals("ASSISTANT", decoded.bundle.conversations.first().messages[1].role)
        assertTrue(decoded.warnings.any { it.contains("角色") })
    }

    @Test
    fun `task detail fields survive import normalization`() {
        val decoded = codec.normalizeForImport(
            BackupBundle(
                taskRecords = listOf(
                    BackupTaskRecord(
                        title = "打开计算器",
                        taskPrompt = "打开计算器并输入 1+1",
                        status = "FAILED",
                        actionCount = 3,
                        summary = "停在桌面",
                        diagnosisLocation = "动作执行 · 第 3 步",
                        diagnosisDetail = "点击后页面未变化",
                        diagnosisSteps = "· 第1步 observe：桌面\n× 第3步 execute：点击失败"
                    )
                )
            )
        )
        val record = decoded.bundle.taskRecords.single()
        assertEquals("打开计算器并输入 1+1", record.taskPrompt)
        assertEquals("动作执行 · 第 3 步", record.diagnosisLocation)
        assertEquals("点击后页面未变化", record.diagnosisDetail)
        assertEquals("· 第1步 observe：桌面\n× 第3步 execute：点击失败", record.diagnosisSteps)
    }

    @Test
    fun `running task becomes interrupted`() {
        val decoded = codec.normalizeForImport(
            BackupBundle(taskRecords = listOf(BackupTaskRecord(title = "旧任务", status = "RUNNING")))
        )
        assertEquals("INTERRUPTED", decoded.bundle.taskRecords.first().status)
    }

    @Test
    fun `imported mcp servers are forced disabled and require confirmation`() {
        val decoded = codec.normalizeForImport(
            BackupBundle(
                mcpServers = listOf(
                    BackupMcpServer(
                        name = "x",
                        displayName = "X",
                        endpointUrl = "https://example.com/mcp",
                        enabled = true,
                        requireConfirmation = false
                    )
                )
            )
        )
        val server = decoded.bundle.mcpServers.first()
        assertFalse(server.enabled)
        assertTrue(server.requireConfirmation)
    }

    @Test
    fun `invalid provider and non-https mcp endpoints are dropped`() {
        val decoded = codec.normalizeForImport(
            BackupBundle(
                providers = listOf(BackupProvider(name = "bad", baseUrl = "file:///etc/passwd")),
                mcpServers = listOf(
                    BackupMcpServer(name = "local", displayName = "Local", endpointUrl = "http://127.0.0.1:8080")
                )
            )
        )
        assertTrue(decoded.bundle.providers.isEmpty())
        assertTrue(decoded.bundle.mcpServers.isEmpty())
        assertEquals(2, decoded.warnings.size)
    }

    @Test
    fun `empty backup round trips`() {
        val json = codec.encode(BackupBundle())
        val decoded = codec.decode(json)
        assertTrue(decoded.bundle.conversations.isEmpty())
        assertNull(decoded.bundle.settings)
        assertTrue(codec.renderMarkdown(decoded.bundle).contains("没有可导出的会话"))
    }

    @Test
    fun `utf8 bom is tolerated`() {
        val json = "\uFEFF" + codec.encode(BackupBundle())
        assertTrue(codec.decode(json).bundle.conversations.isEmpty())
    }

    @Test
    fun `markdown includes title roles and formatted time`() {
        val markdown = codec.renderMarkdown(
            sampleBundle(),
            zoneId = ZoneId.of("Asia/Shanghai"),
            now = 1_760_000_000_000L
        )
        assertTrue(markdown.contains("# TaskWork 会话导出"))
        assertTrue(markdown.contains("## 1. 雨课堂作业"))
        assertTrue(markdown.contains("### 用户"))
        assertTrue(markdown.contains("### 助手"))
        assertTrue(markdown.contains("2025-"))
        assertFalse(markdown.contains("CIPHER"))
    }
}




