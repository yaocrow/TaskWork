package com.taskwork.agent

import com.taskwork.ai.model.ProviderConfig
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide memory of endpoints that rejected native tool calling with a 400.
 *
 * Provider presets and gateways often advertise tool support inaccurately. Without this
 * cache every new phone task would pay one failed request before falling back to JSON.
 * The key includes protocol, base URL and model, so changing any of them retries tools.
 */
object ToolProtocolCache {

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