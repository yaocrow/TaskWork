package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthWallDetectorTest {

    @Test
    fun tiebaLoginGuideIsRecognised() {
        val snapshot = testSnapshot(
            foreground = "com.baidu.tieba",
            nodes = listOf(
                testNode(
                    elementId = 1,
                    viewId = "com.baidu.tieba:id/obfuscated",
                    className = "android.view.View",
                    bounds = ScreenRect(68, 982, 1012, 1058),
                    clickable = true
                ),
                testNode(
                    elementId = 2,
                    className = "android.widget.TextView",
                    text = "手机号注册",
                    bounds = ScreenRect(483, 1100, 598, 1132)
                )
            )
        )
        val message = AuthWallDetector.detect(snapshot, "打开百度贴吧搜索孙笑川吧")
        assertTrue(message.orEmpty().contains("登录"))
        assertTrue(message.orEmpty().contains("手机号注册"))
    }

    @Test
    fun ordinarySearchPageIsNotALoginWall() {
        val snapshot = testSnapshot(
            foreground = "com.baidu.tieba",
            nodes = listOf(
                testNode(elementId = 1, text = "搜索", clickable = true),
                testNode(elementId = 2, text = "孙笑川吧", clickable = true),
                testNode(elementId = 3, text = "关注", clickable = true)
            )
        )
        assertNull(AuthWallDetector.detect(snapshot, "打开百度贴吧搜索孙笑川吧"))
    }

    @Test
    fun explicitLoginTaskIsNotBlocked() {
        val snapshot = testSnapshot(
            foreground = "com.baidu.tieba",
            nodes = listOf(
                testNode(elementId = 1, text = "账号登录", clickable = true),
                testNode(elementId = 2, text = "手机号注册", clickable = true)
            )
        )
        assertNull(AuthWallDetector.detect(snapshot, "帮我登录百度贴吧"))
    }

    @Test
    fun taskWorkOwnScreenIsIgnored() {
        val snapshot = testSnapshot(
            foreground = "com.taskwork",
            nodes = listOf(
                testNode(elementId = 1, text = "登录"),
                testNode(elementId = 2, text = "注册")
            )
        )
        assertNull(AuthWallDetector.detect(snapshot, "随便做点什么"))
    }

    @Test
    fun messageNamesTheGateWithoutInventingACredential() {
        val snapshot = testSnapshot(
            foreground = "com.demo",
            nodes = listOf(
                testNode(elementId = 1, text = "请先登录"),
                testNode(elementId = 2, text = "验证码")
            )
        )
        val message = AuthWallDetector.detect(snapshot, "搜索内容")
        assertTrue(message.orEmpty().contains("不会代你输入账号"))
        assertEquals(false, message.orEmpty().contains("已登录"))
    }
}
