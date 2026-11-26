package com.taskwork.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskModelTierRouterTest {

    @Test
    fun singleActionTasksPreferTheFastModel() {
        assertTrue(TaskModelTierRouter.prefersFastModel("打开微信"))
        assertTrue(TaskModelTierRouter.prefersFastModel("开启 Wi-Fi 开关"))
        assertTrue(TaskModelTierRouter.prefersFastModel("查看电池用量"))
        assertTrue(TaskModelTierRouter.prefersFastModel("open Settings"))
    }

    @Test
    fun multiStepTasksStayOnTheExecutionModel() {
        assertFalse(TaskModelTierRouter.prefersFastModel("打开设置 然后点击 网络和互联网"))
        assertFalse(TaskModelTierRouter.prefersFastModel("搜索附近咖啡店并比较价格"))
        assertFalse(TaskModelTierRouter.prefersFastModel("open Settings then tap Network & Internet"))
    }

    @Test
    fun analyticalOrLongTasksStayOnTheExecutionModel() {
        assertFalse(TaskModelTierRouter.prefersFastModel("推荐三家评分最高的咖啡店"))
        assertFalse(TaskModelTierRouter.prefersFastModel("把屏幕上的所有条目逐一截图整理"))
        assertFalse(
            TaskModelTierRouter.prefersFastModel(
                "打开设置后找到网络和互联网，查看当前连接详情并记录所有字段"
            )
        )
    }

    @Test
    fun blankTaskIsNotFastRouted() {
        assertFalse(TaskModelTierRouter.prefersFastModel("   "))
    }
}
