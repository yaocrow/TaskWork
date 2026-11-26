package com.taskwork.ai

import com.taskwork.ai.network.ProviderException
import com.taskwork.ai.network.StreamingExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Records stream requests and replays pre-canned raw lines. */
class FakeStreamingExecutor(
    private val lines: List<String> = emptyList(),
    private val failureByCall: List<ProviderException?> = emptyList()
) : StreamingExecutor {

    data class StreamCall(val url: String, val headers: Map<String, String>, val body: String)

    val calls = mutableListOf<StreamCall>()

    override fun streamLines(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): Flow<String> = flow {
        val callIndex = calls.size
        calls.add(StreamCall(url, headers, jsonBody))
        failureByCall.getOrNull(callIndex)?.let { throw it }
        lines.forEach { emit(it) }
    }
}
