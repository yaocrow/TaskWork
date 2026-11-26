package com.taskwork.agent

import com.taskwork.phone.model.DeviceContext
import com.taskwork.phone.testNode
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceContextTest {

    @Test
    fun formatsTimeBatteryChargingAndLockState() {
        val block = DeviceContext(
            localTime = "2026-11-14 20:30 周六",
            batteryPercent = 73,
            charging = true,
            screenLocked = true
        ).promptBlock()
        assertTrue(block.contains("2026-11-14 20:30"))
        assertTrue(block.contains("电量 73%"))
        assertTrue(block.contains("正在充电"))
        assertTrue(block.contains("锁屏中"))
        assertTrue(block.contains("不要猜测密码"))
    }

    @Test
    fun deviceFactsAreInjectedIntoThePerStepUserMessageOnly() {
        val observation = testObservation(listOf(testNode(elementId = 1, text = "设置")))
            .copy(deviceContext = DeviceContext("2026-11-14 20:30", 55, false, false))
        val request = ScreenPromptBuilder.buildRequest("打开设置", observation, 1, "")
        val user = request.messages.last().content
        assertTrue(user.contains("电量 55%"))
        assertTrue(user.contains("未充电"))
        assertTrue(user.contains("未锁屏"))
        assertTrue(!request.messages.first().content.contains("电量 55%"))
    }
}