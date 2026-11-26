package com.taskwork.agent

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeoverDiagnosticsTest {

    private fun provider(
        tools: Boolean = true,
        vision: Boolean = true,
        key: String? = "test-key"
    ) = ProviderConfig(
        name = "Test",
        type = ProviderType.OPENAI,
        baseUrl = "https://example.test/v1",
        modelName = "test-model",
        capabilities = ModelCapabilities(
            supportsVision = vision,
            supportsToolCalling = tools
        ),
        apiKey = key
    )

    @Test
    fun minimumConditionsRequireServiceAndProvider() {
        val ready = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(),
            toolMode = AgentToolMode.AUTO,
            toolProtocolUnsupported = false,
            screenshotMode = ScreenshotMode.ON_DEMAND,
            ocrEnabled = true
        )
        assertTrue(ready.canTakeOver)

        val noService = ready.copy(serviceEnabled = false, serviceConnected = false)
        assertFalse(noService.canTakeOver)

        val noKey = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(key = null),
            toolMode = AgentToolMode.AUTO,
            toolProtocolUnsupported = false,
            screenshotMode = ScreenshotMode.ON_DEMAND,
            ocrEnabled = true
        )
        assertFalse(noKey.canTakeOver)
    }

    @Test
    fun jsonModeIsStillAValidTakeoverPath() {
        val diagnostics = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(tools = false),
            toolMode = AgentToolMode.JSON,
            toolProtocolUnsupported = false,
            screenshotMode = ScreenshotMode.OFF,
            ocrEnabled = false
        )
        assertTrue(diagnostics.canTakeOver)
        assertFalse(diagnostics.nativeTools)
    }

    @Test
    fun autoModeDisablesNativeToolsAfterAProtocolRejection() {
        val native = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(tools = true),
            toolMode = AgentToolMode.AUTO,
            toolProtocolUnsupported = false,
            screenshotMode = ScreenshotMode.ON_DEMAND,
            ocrEnabled = false
        )
        assertTrue(native.nativeTools)

        val rejected = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(tools = true),
            toolMode = AgentToolMode.AUTO,
            toolProtocolUnsupported = true,
            screenshotMode = ScreenshotMode.ON_DEMAND,
            ocrEnabled = false
        )
        assertFalse(rejected.nativeTools)
        assertTrue(rejected.canTakeOver)

        val forcedNative = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(tools = false),
            toolMode = AgentToolMode.NATIVE,
            toolProtocolUnsupported = true,
            screenshotMode = ScreenshotMode.ON_DEMAND,
            ocrEnabled = false
        )
        assertTrue(forcedNative.nativeTools)
    }

    @Test
    fun imageScreensNeedVisionOrOcr() {
        val vision = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(tools = true, vision = true),
            toolMode = AgentToolMode.AUTO,
            toolProtocolUnsupported = false,
            screenshotMode = ScreenshotMode.ON_DEMAND,
            ocrEnabled = false
        )
        assertTrue(vision.canReadImageScreens)

        val ocr = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(tools = true, vision = false),
            toolMode = AgentToolMode.AUTO,
            toolProtocolUnsupported = false,
            screenshotMode = ScreenshotMode.OFF,
            ocrEnabled = true
        )
        assertTrue(ocr.canReadImageScreens)
        assertFalse(ocr.screenshotUploadAllowed)

        val neither = TakeoverDiagnosticsEvaluator.evaluate(
            serviceEnabled = true,
            serviceConnected = true,
            provider = provider(tools = true, vision = false),
            toolMode = AgentToolMode.AUTO,
            toolProtocolUnsupported = false,
            screenshotMode = ScreenshotMode.OFF,
            ocrEnabled = false
        )
        assertFalse(neither.canReadImageScreens)
    }
}
