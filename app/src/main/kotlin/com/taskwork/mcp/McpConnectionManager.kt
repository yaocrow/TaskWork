package com.taskwork.mcp

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.headers
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.ReconnectionOptions
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.shared.RequestOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.PaginatedRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.MessageDigest
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Owns reusable MCP SDK connections.
 *
 * Connections are lazy and keyed by server id. The cache fingerprint includes the endpoint,
 * timeouts and a one-way digest of the auth headers, so editing a token closes the old
 * connection instead of reusing an authenticated session with stale credentials.
 */
class McpConnectionManager {
    private data class Connection(
        val fingerprint: String,
        val sdk: Client,
        val http: HttpClient
    ) {
        suspend fun close() {
            runCatching { sdk.close() }
            runCatching { http.close() }
        }
    }

    private val mutex = Mutex()
    private val connections = mutableMapOf<Long, Connection>()

    suspend fun listTools(server: McpServerConfig): McpDiscoveryResult {
        val decision = McpUrlPolicy.validate(server.endpointUrl)
        if (!decision.valid) return McpDiscoveryResult(error = decision.error)
        return try {
            val connection = connectionFor(server)
            val options = RequestOptions(timeout = server.timeoutMs.milliseconds)
            val all = LinkedHashMap<String, Tool>()
            var cursor: String? = null
            var pages = 0
            do {
                val request = ListToolsRequest(
                    cursor?.let { PaginatedRequestParams(cursor = it) }
                )
                val result = connection.sdk.listTools(request, options)
                result.tools.forEach { tool -> all.putIfAbsent(tool.name, tool) }
                cursor = result.nextCursor
                pages++
            } while (!cursor.isNullOrBlank() && pages < MAX_TOOL_PAGES && all.size < MAX_RAW_TOOLS)
            McpDiscoveryResult(tools = all.values.map { it.toDescriptor(server) })
        } catch (e: Exception) {
            McpDiscoveryResult(error = safeError(e, server))
        }
    }

    suspend fun callTool(
        server: McpServerConfig,
        remoteName: String,
        arguments: JsonObject
    ): CallToolResult {
        val connection = connectionFor(server)
        val request = CallToolRequest(
            CallToolRequestParams(name = remoteName, arguments = arguments)
        )
        return connection.sdk.callTool(
            request = request,
            options = RequestOptions(timeout = server.timeoutMs.milliseconds)
        )
    }

    suspend fun close(serverId: Long) {
        val old = mutex.withLock { connections.remove(serverId) }
        old?.close()
    }

    suspend fun closeAll() {
        val old = mutex.withLock {
            val copy = connections.values.toList()
            connections.clear()
            copy
        }
        old.forEach { it.close() }
    }

    private suspend fun connectionFor(server: McpServerConfig): Connection {
        val fingerprint = fingerprint(server)
        mutex.withLock { connections[server.id] }.let { existing ->
            if (existing != null && existing.fingerprint == fingerprint) return existing
        }
        // Network handshakes happen outside the lock so one slow server cannot block others.
        val created = create(server, fingerprint)
        val selected = mutex.withLock {
            val previous = connections[server.id]
            if (previous != null && previous.fingerprint == fingerprint) {
                previous
            } else {
                connections[server.id] = created
                previous
            }
        }
        if (selected !== created) created.close()
        return selected ?: created
    }

    private suspend fun create(server: McpServerConfig, fingerprint: String): Connection {
        val timeout = server.timeoutMs.coerceIn(
            McpServerConfig.MIN_TIMEOUT_MS,
            McpServerConfig.MAX_TIMEOUT_MS
        )
        val http = HttpClient(OkHttp) {
            engine {
                config {
                    followRedirects(false)
                    retryOnConnectionFailure(false)
                    dns(object : Dns {
                        override fun lookup(hostname: String): List<InetAddress> {
                            val addresses = Dns.SYSTEM.lookup(hostname)
                            if (addresses.isEmpty()) throw UnknownHostException(hostname)
                            if (addresses.any(McpUrlPolicy::isBlockedAddress)) {
                                throw UnknownHostException("MCP 服务器解析到了不允许的内网或保留地址")
                            }
                            return addresses
                        }
                    })
                }
            }
            install(HttpTimeout) {
                requestTimeoutMillis = timeout
                connectTimeoutMillis = timeout.coerceAtMost(15_000L)
                socketTimeoutMillis = timeout
            }
            expectSuccess = false
        }
        val transport = StreamableHttpClientTransport(
            client = http,
            url = server.endpointUrl,
            reconnectionOptions = ReconnectionOptions(
                initialReconnectionDelay = 250.milliseconds,
                maxReconnectionDelay = 2.seconds,
                maxRetries = 1
            ),
            maxInlineSseEventSize = server.maxResponseBytes.coerceIn(
                McpServerConfig.MIN_MAX_RESPONSE_BYTES,
                McpServerConfig.MAX_MAX_RESPONSE_BYTES
            ),
            requestBuilder = {
                headers {
                    server.headers.forEach { (name, value) -> append(name, value) }
                }
            }
        )
        val sdk = Client(
            clientInfo = Implementation(name = "TaskWork", version = "0.20.1")
        )
        try {
            withTimeout(timeout) { sdk.connect(transport) }
        } catch (e: Exception) {
            runCatching { sdk.close() }
            runCatching { http.close() }
            throw e
        }
        return Connection(fingerprint = fingerprint, sdk = sdk, http = http)
    }

    private fun fingerprint(server: McpServerConfig): String {
        // A stable SHA-256 digest avoids reusing an authenticated session after a token edit
        // even in the (unlikely) event of a 32-bit String.hashCode collision.
        val digest = MessageDigest.getInstance("SHA-256")
        server.headers.toSortedMap().forEach { (name, value) ->
            digest.update(name.lowercase().toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(value.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        val headerDigest = digest.digest().joinToString("") { "%02x".format(it) }
        return "${server.endpointUrl}|${server.timeoutMs}|${server.maxResponseBytes}|$headerDigest"
    }

    private fun Tool.toDescriptor(server: McpServerConfig): McpToolDescriptor {
        val props = inputSchema.properties
        val schema = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("object"))
            if (props != null) put("properties", props)
            inputSchema.required?.let { required ->
                put(
                    "required",
                    kotlinx.serialization.json.JsonArray(
                        required.map { kotlinx.serialization.json.JsonPrimitive(it) }
                    )
                )
            }
            inputSchema.defs?.let { put("\$defs", it) }
            inputSchema.schema?.let { put("\$schema", kotlinx.serialization.json.JsonPrimitive(it)) }
        }
        val safeDescription = description.orEmpty()
            .replace('\u0000', ' ')
            .take(MAX_DESCRIPTION_CHARS)
        return McpToolDescriptor(
            serverId = server.id,
            serverName = server.name,
            serverDisplayName = server.displayName,
            remoteName = name.take(MAX_REMOTE_NAME_CHARS),
            exposedName = McpToolNames.exposed(server.name, name),
            title = title?.take(120) ?: annotations?.title?.take(120),
            description = safeDescription,
            inputSchema = schema,
            readOnlyHint = annotations?.readOnlyHint,
            destructiveHint = annotations?.destructiveHint,
            idempotentHint = annotations?.idempotentHint,
            openWorldHint = annotations?.openWorldHint
        )
    }

    private fun safeError(error: Throwable, server: McpServerConfig): String {
        var text = error.message ?: error.javaClass.simpleName
        server.headers.values.filter { it.length >= 4 }.forEach { secret ->
            if (secret.isNotBlank()) text = text.replace(secret, "[redacted]")
        }
        text = text.replace(Regex("https?://\\S+"), "[server]")
        return text.replace('\n', ' ').take(MAX_ERROR_CHARS)
    }

    private companion object {
        const val MAX_TOOL_PAGES = 8
        const val MAX_RAW_TOOLS = 200
        const val MAX_DESCRIPTION_CHARS = 800
        const val MAX_REMOTE_NAME_CHARS = 120
        const val MAX_ERROR_CHARS = 300
    }
}