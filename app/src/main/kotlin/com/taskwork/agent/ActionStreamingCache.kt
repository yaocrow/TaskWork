package com.taskwork.agent

import com.taskwork.ai.model.ProviderConfig
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide memory of endpoints that rejected or could not serve an action stream.
 *
 * A gateway can accept normal chat completions yet return 400/404/405 for the streaming
 * variant. Without this cache every phone run would spend one failed streaming request
 * before falling back. The key mirrors [ToolProtocolCache]: protocol + base URL + model,
 * so changing any of them retries streaming.
 */
object ActionStreamingCache {

    private val unsupported = ConcurrentHashMap<String, Boolean>()

    fun isUnsupported(config: ProviderConfig): Boolean =
        unsupported.containsKey(key(config))

    fun markUnsupported(config: ProviderConfig) {
        unsupported[key(config)] = true
    }

    /** Test hook only; production keeps the memory for the process lifetime. */
    internal fun clear() {
        unsupported.clear()
    }

    private fun key(config: ProviderConfig): String =
        "${config.protocol.name}|${config.baseUrl.trim().lowercase()}|${config.modelName.trim().lowercase()}"
}