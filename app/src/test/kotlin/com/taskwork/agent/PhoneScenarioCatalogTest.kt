package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneScenarioCatalogTest {

    @Test
    fun detectsKnownBrowserByPackageWithoutReadingScreenText() {
        val scenario = PhoneScenarioCatalog.detect(
            testSnapshot(listOf(testNode(text = "任意页面")), foreground = "com.android.chrome")
        )
        assertEquals(PhoneScenarioKind.BROWSER, scenario?.kind)
        assertEquals("浏览器", scenario?.title)
        assertTrue(scenario!!.guidance.contains("地址/搜索框"))
    }

    @Test
    fun packagePrefixMatchingDoesNotMatchUnrelatedSuffixes() {
        assertEquals(
            PhoneScenarioKind.MESSAGING,
            PhoneScenarioCatalog.detect(
                testSnapshot(emptyList(), foreground = "com.tencent.mm")
            )?.kind
        )
        assertNull(
            PhoneScenarioCatalog.detect(
                testSnapshot(emptyList(), foreground = "com.example.mm")
            )
        )
    }

    @Test
    fun guessesFormOnlyForMultipleInputsPlusFormAction() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, className = "android.widget.EditText", editable = true),
            testNode(
                ref = 2, elementId = 2, className = "android.widget.EditText", editable = true,
                bounds = ScreenRect(0, 120, 100, 220)
            ),
            testNode(ref = 3, elementId = 3, text = "下一步", clickable = true)
        )
        val scenario = PhoneScenarioCatalog.detect(testSnapshot(nodes, foreground = "com.unknown.miniapp"))
        assertEquals(PhoneScenarioKind.FORM, scenario?.kind)
        assertTrue(scenario!!.matchedBy.contains("页面结构"))
    }

    @Test
    fun unknownSingleInputIsNotGuessedAsAForm() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, className = "android.widget.EditText", editable = true),
            testNode(ref = 2, elementId = 2, text = "下一步", clickable = true)
        )
        assertNull(PhoneScenarioCatalog.detect(testSnapshot(nodes, foreground = "com.unknown.miniapp")))
    }

    @Test
    fun specializedHomeworkPageCanDisableTheFormFallback() {
        val nodes = listOf(
            testNode(ref = 1, elementId = 1, className = "android.widget.EditText", editable = true),
            testNode(
                ref = 2, elementId = 2, className = "android.widget.EditText", editable = true,
                bounds = ScreenRect(0, 120, 100, 220)
            ),
            testNode(ref = 3, elementId = 3, text = "提交", clickable = true)
        )
        assertNull(
            PhoneScenarioCatalog.detect(
                testSnapshot(nodes, foreground = "com.xuetangx.ykt"),
                allowFormFallback = false
            )
        )
    }

    @Test
    fun scenarioGuidanceIsInjectedIntoThePerStepUserMessage() {
        val request = ScreenPromptBuilder.buildRequest(
            task = "帮我在网页里查资料",
            observation = testObservation(
                nodes = listOf(testNode(ref = 1, elementId = 1, text = "搜索")),
                foreground = "com.android.chrome"
            ),
            stepNo = 1,
            feedback = ""
        )
        val user = request.messages.last().content
        assertTrue(user.contains("当前手机场景：浏览器"))
        assertTrue(user.contains("本地按应用包名识别"))
        assertTrue(user.contains("不得改变用户任务"))

        val system = request.messages.first().content
        assertFalse(system.contains("当前手机场景：浏览器"))
    }
}