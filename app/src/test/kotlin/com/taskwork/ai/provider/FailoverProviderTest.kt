package com.taskwork.ai.provider

import com.taskwork.ai.FakeHttpExecutor
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.network.HttpResult
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FailoverProviderTest {

    private val primaryHttp = FakeHttpExecutor()
    private val backupHttp = FakeHttpExecutor()

    private val success = """{"choices":[{"index":0,"message":{"content":"ok"},"finish_reason":"stop"}]}"""

    private fun cfg(id: Long, url: String) = ProviderConfig(
        id = id,
        name = "p$id",
        type = ProviderType.CUSTOM,
        baseUrl = url,
        modelName = "m$id",
        capabilities = ModelCapabilities(),
        apiKey = "key",
        isDefault = id == 1L
    )

    private val primary = OpenAiCompatProvider(cfg(1, "https://p.example/v1"), primaryHttp)
    private val backup = OpenAiCompatProvider(cfg(2, "https://b.example/v1"), backupHttp)

    private val msgs = listOf(ChatMessage(ChatRole.USER, "hi"))

    @Test
    fun primarySuccessDoesNotTouchBackup() = runBlocking {
        primaryHttp.enqueue(HttpResult(200, success))
        val failover = FailoverProvider(primary, backup)

        val reply = failover.sendMessage(msgs)
        assertEquals("ok", reply.text)
        assertEquals(0, failover.failoverCount)
        assertEquals(0, backupHttp.calls.size)
    }

    @Test
    fun retryableFailureMovesToBackup() = runBlocking {
        primaryHttp.enqueue(HttpResult(429, """{"error":{"message":"limit"}}"""))
        backupHttp.enqueue(HttpResult(200, success))
        val failover = FailoverProvider(primary, backup)

        val reply = failover.sendMessage(msgs)
        assertEquals("ok", reply.text)
        assertEquals(1, failover.failoverCount)
        assertEquals(1, backupHttp.calls.size)
        assertEquals("https://b.example/v1/chat/completions", backupHttp.lastCall().url)
    }

    @Test
    fun nonRetryableAuthIsNotFailedOver() = runBlocking {
        primaryHttp.enqueue(HttpResult(401, """{"error":{"message":"bad"}}"""))
        val failover = FailoverProvider(primary, backup)

        try {
            failover.sendMessage(msgs)
            throw AssertionError("expected exception")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.AUTH, e.kind)
        }
        assertEquals(0, backupHttp.calls.size)
        assertEquals(0, failover.failoverCount)
    }

    @Test
    fun backupFailurePropagatesWithoutLooping() = runBlocking {
        primaryHttp.enqueue(HttpResult(500, "{}"))
        backupHttp.enqueue(HttpResult(503, "{}"))
        val failover = FailoverProvider(primary, backup)

        try {
            failover.sendMessage(msgs)
            throw AssertionError("expected exception")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.SERVER, e.kind)
        }
        // Exactly one call to each, never a retry loop.
        assertEquals(1, primaryHttp.calls.size)
        assertEquals(1, backupHttp.calls.size)
    }

    @Test
    fun openBreakerSkipsPrimary() = runBlocking {
        val breaker = CircuitBreaker(failureThreshold = 1)
        breaker.recordFailure() // trips open immediately
        assertTrue(breaker.currentState() == CircuitBreaker.State.OPEN)

        backupHttp.enqueue(HttpResult(200, success))
        val failover = FailoverProvider(primary, backup, breaker)

        val reply = failover.sendMessage(msgs)
        assertEquals("ok", reply.text)
        assertEquals(0, primaryHttp.calls.size)
        assertEquals(1, backupHttp.calls.size)
    }

    /** Minimal AIProvider whose stream is scripted or fails on demand. */
    private class StubStreamProvider(
        override val config: ProviderConfig,
        private val chunks: Flow<String>,
        private val failure: ProviderException? = null
    ) : AIProvider {
        var streamCalls = 0
        override suspend fun sendMessage(messages: List<ChatMessage>) = error("unused")
        override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("unused")
        override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flow {
            streamCalls++
            if (failure != null) throw failure
            chunks.collect { emit(it) }
        }
        override suspend fun requestAction(request: MultimodalRequest) = error("unused")
        override suspend fun testConnection() = error("unused")
        override fun getModelCapabilities() = config.capabilities
    }

    /** Scripted usage-aware stream used to verify events survive the failover wrapper. */
    private class StubUsageStreamProvider(
        override val config: ProviderConfig,
        private val events: Flow<ProviderStreamEvent>
    ) : AIProvider {
        override suspend fun sendMessage(messages: List<ChatMessage>) = error("unused")
        override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("unused")
        override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()
        override fun streamResponseWithUsage(
            messages: List<ChatMessage>
        ): Flow<ProviderStreamEvent> = events
        override suspend fun requestAction(request: MultimodalRequest) = error("unused")
        override suspend fun testConnection() = error("unused")
        override fun getModelCapabilities() = config.capabilities
    }

    @Test
    fun streamUsageEventPassesThroughFailover() = runBlocking {
        val sample = UsageSample(
            "primary",
            "m1",
            TokenUsage(promptTokens = 10, completionTokens = 5, totalTokens = 15)
        )
        val primary = StubUsageStreamProvider(
            cfg(1, "u"),
            flowOf(ProviderStreamEvent.Text("ok"), ProviderStreamEvent.Usage(sample))
        )
        val backup = StubStreamProvider(cfg(2, "u"), flowOf("x"))
        val events = FailoverProvider(primary, backup).streamResponseWithUsage(msgs).toList()

        assertEquals(2, events.size)
        assertEquals(sample, (events.last() as ProviderStreamEvent.Usage).sample)
        assertEquals(0, backup.streamCalls)
    }

    @Test
    fun streamPrimarySuccessDoesNotTouchBackup() = runBlocking {
        val primary = StubStreamProvider(cfg(1, "u"), flowOf("a", "b"))
        val backup = StubStreamProvider(cfg(2, "u"), flowOf("x"))
        val failover = FailoverProvider(primary, backup)

        val out = failover.streamResponse(msgs).toList()
        assertEquals(listOf("a", "b"), out)
        assertEquals(0, failover.failoverCount)
        assertEquals(0, backup.streamCalls)
    }

    @Test
    fun streamRetryableFailureFailsOverToBackup() = runBlocking {
        val primary = StubStreamProvider(
            cfg(1, "u"), flowOf(), ProviderException(ProviderErrorKind.SERVER, "boom")
        )
        val backup = StubStreamProvider(cfg(2, "u"), flowOf("x", "y"))
        val failover = FailoverProvider(primary, backup)

        val out = failover.streamResponse(msgs).toList()
        assertEquals(listOf("x", "y"), out)
        assertEquals(1, failover.failoverCount)
        assertEquals(1, backup.streamCalls)
    }

    @Test
    fun streamNonRetryableAuthDoesNotFailOver() = runBlocking {
        val primary = StubStreamProvider(
            cfg(1, "u"), flowOf(), ProviderException(ProviderErrorKind.AUTH, "bad")
        )
        val backup = StubStreamProvider(cfg(2, "u"), flowOf("x"))
        val failover = FailoverProvider(primary, backup)

        try {
            failover.streamResponse(msgs).toList()
            throw AssertionError("expected exception")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.AUTH, e.kind)
        }
        assertEquals(0, backup.streamCalls)
    }

    /** Emits a prefix, then fails — simulating a stream that dies mid-answer. */
    private class EmitThenFailProvider(
        override val config: ProviderConfig,
        private val chunks: List<String>,
        private val failure: ProviderException
    ) : AIProvider {
        var streamCalls = 0
        override suspend fun sendMessage(messages: List<ChatMessage>) = error("unused")
        override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("unused")
        override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flow {
            streamCalls++
            chunks.forEach { emit(it) }
            throw failure
        }
        override suspend fun requestAction(request: MultimodalRequest) = error("unused")
        override suspend fun testConnection() = error("unused")
        override fun getModelCapabilities() = config.capabilities
    }

    @Test
    fun streamFailureAfterFirstTokenDoesNotReplayFromBackup() = runBlocking {
        val primary = EmitThenFailProvider(
            cfg(1, "u"),
            listOf("已输出"),
            ProviderException(ProviderErrorKind.SERVER, "连接中断")
        )
        val backup = StubStreamProvider(cfg(2, "u"), flowOf("重复内容"))
        val failover = FailoverProvider(primary, backup)

        val collected = mutableListOf<String>()
        val outcome = runCatching { failover.streamResponse(msgs).collect { collected.add(it) } }

        assertEquals(listOf("已输出"), collected)
        assertTrue(outcome.isFailure)
        assertEquals(ProviderErrorKind.SERVER, (outcome.exceptionOrNull() as ProviderException).kind)
        // Replaying the backup would have duplicated already-visible text.
        assertEquals(0, backup.streamCalls)
    }
}
