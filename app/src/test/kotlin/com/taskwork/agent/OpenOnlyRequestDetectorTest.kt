package com.taskwork.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenOnlyRequestDetectorTest {

    @Test
    fun `plain chinese launch is open only`() {
        assertTrue(OpenOnlyRequestDetector.isOpenOnly("打开百度地图"))
    }

    @Test
    fun `settings launch stays open only`() {
        assertTrue(OpenOnlyRequestDetector.isOpenOnly("打开设置"))
    }

    @Test
    fun `launch followed by search is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("打开百度地图并搜索“南宁东站”"))
    }

    @Test
    fun `launch followed by search without conjunction is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("打开百度贴吧搜索孙笑川吧"))
    }

    @Test
    fun `launch followed by send message is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("打开微信发消息给张三"))
    }

    @Test
    fun `launch followed by view is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("打开文件管理查看下载"))
    }

    @Test
    fun `launch followed by buy is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("打开淘宝买手机"))
    }

    @Test
    fun `camera launch followed by photo is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("启动相机拍照"))
    }

    @Test
    fun `english launch and search is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("Open Settings and search for battery"))
    }

    @Test
    fun `plain english launch is open only`() {
        assertTrue(OpenOnlyRequestDetector.isOpenOnly("Open Settings"))
    }

    @Test
    fun `rewritten launch description is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为“计算器”的应用（com.android.calculator）"
            )
        )
    }

    @Test
    fun `rewritten launch followed by click is not open only`() {
        assertFalse(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为「TaskWork Demo Target」的应用" +
                    "（包名 com.taskwork.demotarget），进入其主界面后，" +
                    "找到文案为「点击按钮」的按钮并点击一次。"
            )
        )
    }

    @Test
    fun `launch followed by click is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("打开抖音点击首页"))
    }

    @Test
    fun `explicit open only boundary keeps launch shortcut`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在手机上打开名为「TaskWork Demo Target」的应用（包名 com.taskwork.demotarget），" +
                    "启动并进入其主界面即可。执行边界：用户本次只要求打开应用，" +
                    "未要求任何点击、输入、滑动或其他操作，因此到达主界面后立即停止，" +
                    "不要点击任何按钮、不要输入、不要滚动。"
            )
        )
    }

    @Test
    fun `explicit boundary only launches slash actions`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在当前 Android 手机上打开名为 “TaskWork Demo Target” 的应用或目标页面。" +
                    "目标结果：启动该应用并停留在其首页/主界面。" +
                    "执行边界：仅执行打开/启动操作，不进行登录、提交、发送、购买、删除等动作。" +
                    "必达结果：说明实际打开的应用名称和当前所在页面。"
            )
        )
    }

    @Test
    fun `explicit boundary with 仅完成打开 keeps shortcut`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用。" +
                    "执行：在桌面/应用列表中找到并启动该应用；若当前页面不是该应用，先返回桌面再启动。" +
                    "边界：仅完成打开并进入其主界面/首页，不做任何点击、输入或其他功能操作。" +
                    "必达结果：确认应用是否成功打开。"
            )
        )
    }

    @Test
    fun `rewritten launch with startup confirmation is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为“TaskWork Demo Target”的应用，" +
                    "并确认该应用已成功启动到其主界面。"
            )
        )
    }

    @Test
    fun `open only claim after semicolon keeps shortcut`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在用户当前 Android 手机上打开名为“TaskWork Demo Target”的应用，" +
                    "启动并进入其主界面；仅执行打开操作，不进行登录、点击业务功能、" +
                    "提交、发送、购买、支付、删除、修改设置等有副作用的动作。" +
                    "完成后确认应用是否成功打开。"
            )
        )
    }

    @Test
    fun `explicit open only boundary cannot hide a click in main instruction`() {
        assertFalse(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为「TaskWork Demo Target」的应用，" +
                    "找到文案为「点击按钮」的按钮并点击一次。" +
                    "执行边界：用户本次只要求打开应用，未要求任何点击。"
            )
        )
    }

    @Test
    fun `scroll task with boundary is not open only`() {
        assertFalse(
            OpenOnlyRequestDetector.isOpenOnly(
                "打开名为「TaskWork Demo Target」的应用，进入主界面后，" +
                    "对可滚动列表执行向下滑动。" +
                    "执行边界：只做打开应用和滑动两件事，不要点击按钮、不要输入。"
            )
        )
    }

    @Test
    fun `empty task is not open only`() {
        assertFalse(OpenOnlyRequestDetector.isOpenOnly("   "))
    }
    @Test
    fun `labeled rewritten launch with delivery report is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用。" +
                    "执行：在桌面或应用列表中找到并启动该应用；若未找到，说明未安装或名称不匹配，" +
                    "不要随意打开其他相似应用。" +
                    "交付：返回启动结果，并简要描述打开后页面的关键内容或状态；" +
                    "不要执行登录、提交、发送、删除等有外部副作用的操作。"
            )
        )
    }

    @Test
    fun `delivery report cannot hide a click in main instruction`() {
        assertFalse(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用，" +
                    "找到文案为「点击按钮」的按钮并点击一次。" +
                    "交付：返回点击结果。"
            )
        )
    }
    @Test
    fun `labeled launch alone is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用。"
            )
        )
    }

    @Test
    fun `labeled launch with negative execution is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用。" +
                    "执行：在桌面或应用列表中找到并启动该应用；若未找到，" +
                    "不要随意打开其他相似应用。"
            )
        )
    }

    @Test
    fun `labeled launch with delivery return is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用。" +
                    "交付：返回启动结果。"
            )
        )
    }
    @Test
    fun `labeled launch with detailed delivery report is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用。" +
                    "执行：在桌面或应用列表中找到并启动该应用；若未找到，说明未安装或名称不匹配，" +
                    "不要随意打开其他相似应用。" +
                    "交付：返回启动结果，并简要描述打开后页面的关键内容或状态。"
            )
        )
    }

    @Test
    fun `labeled launch with forbidden actions after delivery is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "目标：在这台 Android 手机上打开名为“TaskWork Demo Target”的应用。" +
                    "交付：返回启动结果；不要执行登录、提交、发送、删除等有外部副作用的操作。"
            )
        )
    }
    @Test
    fun `rewritten launch with foreground confirmation is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为「TaskWork Demo Target」的应用" +
                    "（包名 com.taskwork.demotarget），确认其进入前台显示即可；" +
                    "不需要在应用内执行任何点击、输入或其他操作。"
            )
        )
    }

    @Test
    fun `launch that enters settings is not open only`() {
        assertFalse(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为「设置」的应用，进入 Wi-Fi 设置页。"
            )
        )
    }
    @Test
    fun `mobile rewrite with 只需打开 is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在手机上打开名为“TaskWork Demo Target”的应用。" +
                    "只需打开该应用即可，无需进行其他操作。"
            )
        )
    }

    @Test
    fun `rewritten launch with entering its home is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为「TaskWork Demo Target」的应用" +
                    "（包名 com.taskwork.demotarget）。目标结果：该应用被启动并处于前台，" +
                    "确认已进入其首页界面。执行边界：仅启动并打开该应用，" +
                    "不要点击应用内的任何测试控件。"
            )
        )
    }
    @Test
    fun `rewritten launch with result and fallback sections is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为“TaskWork Demo Target”的应用" +
                    "（或该名称对应的目标页面）。目标结果：成功进入该应用/页面并停留在其首页" +
                    "或当前打开的界面。执行方式：优先通过桌面图标或应用列表查找并启动；" +
                    "若当前界面不是该应用，先返回或重新查找，不要误点其他应用。" +
                    "执行边界：仅完成打开动作，不进行登录、点击功能按钮、提交、发送、购买、" +
                    "删除等任何有副作用的操作。必达结果：返回是否成功打开、应用或页面当前显示的主要内容；" +
                    "若未找到该应用，列出最接近的候选名称并说明未打开。"
            )
        )
    }

    @Test
    fun `rewritten launch with locator search is open only`() {
        assertTrue(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为“TaskWork Demo Target”的应用：" +
                    "可通过桌面图标或应用列表搜索定位并启动它，确认已成功进入该应用界面；" +
                    "除打开应用外不要执行其他操作。finish 时说明是否成功打开以及当前所在界面。"
            )
        )
    }

    @Test
    fun `in app search after launch is not open only`() {
        assertFalse(
            OpenOnlyRequestDetector.isOpenOnly(
                "在这台 Android 手机上打开名为「微博」的应用，搜索「南宁东站」并查看结果。"
            )
        )
    }
}