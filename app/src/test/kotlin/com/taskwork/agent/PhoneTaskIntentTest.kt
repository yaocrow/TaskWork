package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTaskIntentTest {

    @Test
    fun directDeviceCommandsAreDetected() {
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("打开微信"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("回到首页"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("点一下屏幕右下角的按钮"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("帮我给张三发一条消息"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("在微信里搜索 TaskWork"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("帮我弄一下微信"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("点首页"))
    }

    @Test
    fun explicitPhonePrefixWinsEvenForShortCommands() {
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("手机：打开设置"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("@手机 返回"))
    }

    @Test
    fun knowledgeQuestionsStayInNormalChat() {
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("怎么打开微信的扫一扫？"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("微信怎么发消息"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("如何关闭应用通知"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("登录失败怎么办"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("为什么点不动首页？"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("帮我分析微信的商业模式"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("帮我分析一下微信的商业模式"))
    }

    @Test
    fun codeAndCreativeRequestsStayInNormalChat() {
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("帮我写一段打开文件的代码"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("帮我写一条发给张三的消息"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("帮我写一个打开微信的脚本"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("解释一下这个 API 的返回结构"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("打开思路，写一个标题"))
    }

    @Test
    fun casualChatIsNotHijacked() {
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("今天天气怎么样"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("给我讲个笑话"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("总结一下这段话"))
    }

    @Test
    fun strongSignalOnlyOverridesModelChatForUnambiguousCommands() {
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("打开微信"))
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("帮我返回上一页"))
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("帮我把字体调大"))
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("在微信里搜索 TaskWork"))
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("帮我弄一下微信"))
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("手机：打开设置"))

        assertFalse(PhoneTaskIntent.looksLikeStrongPhoneTask("搜索天气"))
        assertFalse(PhoneTaskIntent.looksLikeStrongPhoneTask("怎么打开微信"))
        assertFalse(PhoneTaskIntent.looksLikeStrongPhoneTask("帮我分析微信的商业模式"))
        assertFalse(PhoneTaskIntent.looksLikeStrongPhoneTask("帮我写一条发给张三的消息"))
        assertFalse(PhoneTaskIntent.looksLikeStrongPhoneTask("今天天气怎么样"))
    }

    @Test
    fun englishDeviceCommandsRouteToThePhoneAgent() {
        // The device executor only reads Chinese screen text, but the goal may be English.
        assertTrue(
            PhoneTaskIntent.looksLikePhoneTask(
                "Open Settings and read the CPU temperature in Celsius"
            )
        )
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("Turn on Bluetooth"))
        assertTrue(
            PhoneTaskIntent.looksLikeStrongPhoneTask(
                "Open Settings and enable dark theme"
            )
        )
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("Toggle Wi-Fi on my phone"))
        // A pure English question stays a chat answer.
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("What is a CPU temperature?"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("Explain how Android settings work"))
    }

    @Test
    fun optOutMarkerDisablesTakeover() {
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("不要操控手机，只聊天"))
        assertFalse(PhoneTaskIntent.looksLikePhoneTask("别动手机，回答我就行"))
    }

    @Test
    fun explicitTaskPrefixIsDeterministic() {
        assertEquals("打开设置", PhoneTaskIntent.explicitPhoneTask("手机任务：打开设置"))
        assertEquals("打开设置", PhoneTaskIntent.explicitPhoneTask("手机任务:打开设置"))
        assertEquals("打开设置", PhoneTaskIntent.explicitPhoneTask("  手机任务： 打开设置  "))
        assertEquals("打开设置", PhoneTaskIntent.explicitPhoneTask("手机：打开设置"))
        assertEquals("打开设置", PhoneTaskIntent.explicitPhoneTask("PHONE: 打开设置"))
        assertEquals("打开设置", PhoneTaskIntent.explicitPhoneTask("phone: 打开设置"))
        assertEquals("返回", PhoneTaskIntent.explicitPhoneTask("@手机 返回"))
        assertTrue(PhoneTaskIntent.looksLikePhoneTask("手机任务：打开设置"))
        assertTrue(PhoneTaskIntent.looksLikeStrongPhoneTask("手机任务：打开设置"))
    }

    @Test
    fun explicitTaskPrefixKeepsFullTaskBody() {
        val body = "打开 Demo，点击「点击按钮」2 次，确认「列表点击次数」为 2"
        assertEquals(body, PhoneTaskIntent.explicitPhoneTask("手机任务：$body"))
    }

    @Test
    fun explicitTaskPrefixRejectsEmptyBodyAndOptOut() {
        assertNull(PhoneTaskIntent.explicitPhoneTask("手机任务："))
        assertNull(PhoneTaskIntent.explicitPhoneTask("手机任务：   "))
        assertNull(PhoneTaskIntent.explicitPhoneTask("手机任务：不要操控手机，只聊天"))
        assertNull(PhoneTaskIntent.explicitPhoneTask("打开设置"))
        assertNull(PhoneTaskIntent.explicitPhoneTask("今天天气怎么样"))
    }

    @Test
    fun explicitPrefixDoesNotBypassOptOutOrEmptyBody() {
        for (text in listOf(
            "手机任务：不要操控手机，只聊天",
            "手机任务：",
            "手机任务：   ",
            "PHONE:"
        )) {
            assertTrue(PhoneTaskIntent.hasExplicitPhonePrefix(text))
            assertFalse(PhoneTaskIntent.looksLikePhoneTask(text))
            assertFalse(PhoneTaskIntent.looksLikeStrongPhoneTask(text))
            assertNull(PhoneTaskIntent.explicitPhoneTask(text))
        }
    }
}
