package com.taskwork.agent

import com.taskwork.ai.model.ProviderConfig

/**
 * The conditions a normal chat message needs before TaskWork can hand it to PhoneAgent.
 *
 * These are deliberately shown as separate facts instead of one "is it working" boolean:
 * a connected accessibility service is enough to open the phone path, but the model request
 * still needs a provider and a usable API key. Native tool calling and vision are
 * optimisations with local fallbacks, so they are warnings rather than hard blockers.
 */
data class TakeoverDiagnostics(
    val serviceEnabled: Boolean,
    val serviceConnected: Boolean,
    val providerReady: Boolean,
    val nativeTools: Boolean,
    val visionReady: Boolean,
    val ocrFallbackReady: Boolean,
    val screenshotUploadAllowed: Boolean
) {
    /** The minimum needed before ChatAgent can start and PhoneAgent can run. */
    val canTakeOver: Boolean
        get() = serviceEnabled && serviceConnected && providerReady

    /** Whether a screen with no readable text still has a chance to be understood. */
    val canReadImageScreens: Boolean
        get() = visionReady || ocrFallbackReady
}

object TakeoverDiagnosticsEvaluator {

    fun evaluate(
        serviceEnabled: Boolean,
        serviceConnected: Boolean,
        provider: ProviderConfig?,
        toolMode: AgentToolMode,
        toolProtocolUnsupported: Boolean,
        screenshotMode: ScreenshotMode,
        ocrEnabled: Boolean
    ): TakeoverDiagnostics {
        val providerReady = provider != null &&
            (!provider.needsApiKey || provider.hasApiKey)
        val providerSupportsTools = provider?.capabilities?.supportsToolCalling == true
        val nativeTools = when (toolMode) {
            // Forcing NATIVE is an explicit user choice; the first request may still fail
            // and PhoneAgent will then fall back to JSON for that run.
            AgentToolMode.NATIVE -> providerReady
            AgentToolMode.JSON -> false
            AgentToolMode.AUTO -> providerReady &&
                providerSupportsTools &&
                !toolProtocolUnsupported
        }
        val visionReady = provider != null && provider.capabilities.supportsVision
        return TakeoverDiagnostics(
            serviceEnabled = serviceEnabled,
            serviceConnected = serviceConnected,
            providerReady = providerReady,
            nativeTools = nativeTools,
            visionReady = visionReady,
            ocrFallbackReady = ocrEnabled,
            screenshotUploadAllowed = screenshotMode.allowsUpload
        )
    }
}
