package com.taskwork.ai

import com.taskwork.ai.network.HttpExecutor
import com.taskwork.ai.network.HttpResult

/**
 * In-memory [HttpExecutor] for unit tests. It records every call and returns queued
 * results in order, so request construction and failover can be asserted without a network.
 */
class FakeHttpExecutor : HttpExecutor {

    data class Call(
        val url: String,
        val bearerToken: String?,
        val body: String,
        val headers: Map<String, String> = emptyMap()
    )

    data class GetCall(val url: String, val headers: Map<String, String>)

    val calls = mutableListOf<Call>()
    val getCalls = mutableListOf<GetCall>()
    private val queued = ArrayDeque<HttpResult>()

    /** Result returned when the queue is empty. */
    var defaultResult: HttpResult? = null

    fun enqueue(result: HttpResult) {
        queued.add(result)
    }

    fun lastCall(): Call = calls.last()
    fun lastGet(): GetCall = getCalls.last()

    override suspend fun post(url: String, bearerToken: String?, jsonBody: String): HttpResult {
        calls.add(
            Call(
                url = url,
                bearerToken = bearerToken,
                body = jsonBody,
                headers = if (bearerToken.isNullOrEmpty()) emptyMap() else mapOf("Authorization" to bearerToken)
            )
        )
        return next()
    }

    override suspend fun postWithHeaders(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): HttpResult {
        calls.add(
            Call(
                url = url,
                bearerToken = HttpExecutor.authorization(headers),
                body = jsonBody,
                headers = headers
            )
        )
        return next()
    }

    override suspend fun get(url: String, headers: Map<String, String>): HttpResult {
        getCalls.add(GetCall(url, headers))
        return next()
    }

    private fun next(): HttpResult =
        if (queued.isNotEmpty()) queued.removeFirst()
        else defaultResult ?: error("FakeHttpExecutor has no result configured")
}
