package com.taskwork.agent

import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.ChatRole
import com.taskwork.ai.provider.ImageRef
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/** Result of the optional native-tool probe, kept separate from plain connectivity. */
data class ToolProtocolProbe(
    val ok: Boolean,
    val message: String
)

/**
 * Real image-in / text-out evidence. A model that only echoes "I cannot see images" or
 * returns prose unrelated to the image is not treated as vision-capable.
 */
data class VisionProbe(
    val supported: Boolean,
    val message: String,
    val latencyMs: Long = 0,
    val responseText: String = ""
)

/**
 * Process-local verification cache. It is only written after a real image request
 * completed; network failures never mark a model as blind. PhoneAgent reads this so a
 * failed probe immediately stops sending screenshots for this process instead of
 * pretending vision still works.
 */
object VisionCapabilityCache {
    private val results = ConcurrentHashMap<String, Boolean>()

    fun key(config: ProviderConfig): String =
        "${config.id}|${config.baseUrl}|${config.modelName}"

    fun isConfirmedUnsupported(config: ProviderConfig): Boolean =
        results[key(config)] == false

    internal fun record(config: ProviderConfig, supported: Boolean) {
        results[key(config)] = supported
    }
}

/**
 * A real, minimal probe of the selected provider:
 *  - one tiny chat completion proves endpoint + API key + model;
 *  - when native tools are expected, one no-side-effect tool call proves the tool protocol;
 *  - when requested, one generated image with known text proves the model actually sees images.
 *
 * Nothing here touches the phone. A failed tool/vision probe is advisory: PhoneAgent can still
 * fall back to the compatibility JSON protocol or the UI tree/OCR channels.
 */
data class ProviderProbeReport(
    val connected: Boolean,
    val latencyMs: Long,
    val message: String,
    val toolProtocol: ToolProtocolProbe? = null,
    val vision: VisionProbe? = null
)

object ProviderProbe {

    const val DEFAULT_TIMEOUT_MS = 15_000L

    /** Known characters drawn into the probe image. */
    const val VISION_PROBE_TEXT = "TW7K"

    private val reportStatusTool = ToolDefinition(
        name = "report_status",
        description = "Report that the tool channel is reachable. Call this exactly once. " +
            "It has no side effects and performs no device action.",
        parameters = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {})
            put("additionalProperties", false)
        }
    )

    suspend fun run(
        provider: AIProvider,
        includeToolProbe: Boolean,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        includeVisionProbe: Boolean = false,
        visionImage: ImageRef? = null
    ): ProviderProbeReport {
        val startedAt = System.nanoTime()
        val connection = try {
            withTimeout(timeoutMs) { provider.testConnection() }
        } catch (e: TimeoutCancellationException) {
            return ProviderProbeReport(
                connected = false,
                latencyMs = elapsedMs(startedAt),
                message = "接口请求超时（${timeoutMs / 1000} 秒）"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ProviderProbeReport(
                connected = false,
                latencyMs = elapsedMs(startedAt),
                message = "接口请求失败：${e.message ?: e.javaClass.simpleName}"
            )
        }

        val latency = connection.latencyMs ?: elapsedMs(startedAt)
        if (!connection.connected) {
            return ProviderProbeReport(
                connected = false,
                latencyMs = latency,
                message = connection.message
            )
        }

        val toolProbe = if (includeToolProbe) {
            probeNativeTool(provider, timeoutMs)
        } else {
            null
        }
        val visionProbe = if (includeVisionProbe) {
            probeVision(provider, visionImage, timeoutMs)
        } else {
            null
        }
        return ProviderProbeReport(
            connected = true,
            latencyMs = latency,
            message = connection.message,
            toolProtocol = toolProbe,
            vision = visionProbe
        )
    }

    private suspend fun probeNativeTool(
        provider: AIProvider,
        timeoutMs: Long
    ): ToolProtocolProbe {
        val request = MultimodalRequest(
            messages = listOf(
                ChatMessage(
                    ChatRole.SYSTEM,
                    "This is a connectivity probe. You must call the report_status tool exactly " +
                        "once. Do not answer with prose and do not perform any device action."
                ),
                ChatMessage(ChatRole.USER, "Call report_status now.")
            ),
            tools = listOf(reportStatusTool)
        )
        val reply = try {
            withTimeout(timeoutMs) { provider.requestAction(request) }
        } catch (e: TimeoutCancellationException) {
            return ToolProtocolProbe(
                ok = false,
                message = "工具探测超时（${timeoutMs / 1000} 秒），PhoneAgent 会回退兼容 JSON"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ToolProtocolProbe(
                ok = false,
                message = "工具探测失败：${e.message ?: e.javaClass.simpleName}，可回退兼容 JSON"
            )
        }

        val call = reply.toolCalls.firstOrNull { it.name == "report_status" }
        return if (call != null) {
            ToolProtocolProbe(true, "原生工具调用成功")
        } else {
            val other = reply.toolCalls.firstOrNull()?.name
            ToolProtocolProbe(
                false,
                if (other != null) {
                    "模型调用了「$other」而不是 report_status，PhoneAgent 会回退兼容 JSON"
                } else {
                    "模型没有返回工具调用（可能只回了文字），PhoneAgent 会回退兼容 JSON"
                }
            )
        }
    }

    private suspend fun probeVision(
        provider: AIProvider,
        image: ImageRef?,
        timeoutMs: Long
    ): VisionProbe {
        if (!provider.config.capabilities.supportsVision) {
            return VisionProbe(
                supported = false,
                message = "当前模型未声明视觉能力，跳过视觉实测；将使用 UI 树 / OCR"
            )
        }
        if (image == null) {
            return VisionProbe(
                supported = false,
                message = "未提供视觉探测图片，跳过视觉实测"
            )
        }

        val startedAt = System.nanoTime()
        val request = MultimodalRequest(
            messages = listOf(
                ChatMessage(
                    ChatRole.SYSTEM,
                    "这是一次视觉能力探测。只回答图片里实际可见的字符，不要解释，不要猜测。"
                ),
                ChatMessage(
                    ChatRole.USER,
                    "图中只有一行人工生成的字母和数字。请只回复这一行字符。"
                )
            ),
            images = listOf(image)
        )
        val reply = try {
            withTimeout(timeoutMs) { provider.sendMultimodalMessage(request) }
        } catch (e: TimeoutCancellationException) {
            return VisionProbe(
                supported = false,
                message = "视觉实测超时（${timeoutMs / 1000} 秒），未确认模型能否读图",
                latencyMs = elapsedMs(startedAt)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return VisionProbe(
                supported = false,
                message = "视觉实测请求失败：${e.message ?: e.javaClass.simpleName}",
                latencyMs = elapsedMs(startedAt)
            )
        }

        val normalized = reply.text.uppercase().filter { it.isLetterOrDigit() }
        val supported = normalized.contains(VISION_PROBE_TEXT)
        val elapsed = elapsedMs(startedAt)
        VisionCapabilityCache.record(provider.config, supported)
        return VisionProbe(
            supported = supported,
            message = if (supported) {
                "视觉实测通过：模型读出了测试图中的「$VISION_PROBE_TEXT」"
            } else {
                val excerpt = reply.text.trim().take(80).ifBlank { "空回复" }
                "视觉实测未通过：模型回复「$excerpt」，没有读出测试图文字"
            },
            latencyMs = elapsed,
            responseText = reply.text.take(120)
        )
    }

    private fun elapsedMs(startedAt: Long): Long =
        ((System.nanoTime() - startedAt) / 1_000_000).coerceAtLeast(0)
}