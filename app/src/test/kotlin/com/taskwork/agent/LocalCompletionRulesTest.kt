package com.taskwork.agent

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.ocr.OcrLine
import com.taskwork.phone.ocr.OcrObservation
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCompletionRulesTest {

    @Test
    fun confirmsAnExplicitNumericCountThatTheFinalPageActuallyDisplays() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开 TaskWork Demo Target 应用，然后连续点击「列表条目 1」两次。" +
                "完成后确认页面上显示的列表点击次数为 2。",
            finishMessage = "已连续点击列表条目 1 两次",
            observation = observation(
                testNode(
                    text = "列表点击次数（任意条目）：2",
                    bounds = ScreenRect(40, 600, 1040, 660)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("numeric-confirmation", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun refusesANumericConfirmationWhenTheDisplayedCountDiffers() {
        val evidence = LocalCompletionRules.evaluate(
            task = "完成后确认页面上的列表点击次数为 2",
            finishMessage = "已完成",
            observation = observation(
                testNode(
                    text = "列表点击次数（任意条目）：1",
                    bounds = ScreenRect(40, 600, 1040, 660)
                )
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }
    @Test
    fun refusesNumericEvidenceWhenANavigationFollowsIt() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开 TaskWork Demo Target，进入 Canvas 计数页，点击「点击计数」两次，" +
                "确认「Canvas 计数」为2，然后点击「打开详情页」",
            finishMessage = "已点击「打开详情页」，详情页已打开",
            observation = observation(
                testNode(
                    text = "Canvas 计数：2",
                    bounds = ScreenRect(40, 80, 1000, 180)
                ),
                testNode(
                    text = "打开详情页",
                    clickable = true,
                    bounds = ScreenRect(40, 300, 300, 380)
                )
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun refusesNumericEvidenceWhenTheLastConnectorIntroducesAClick() {
        val evidence = LocalCompletionRules.evaluate(
            task = "确认「Canvas 计数」为2，最后点击「打开详情页」",
            finishMessage = "已打开详情页",
            observation = observation(
                testNode(
                    text = "Canvas 计数：2",
                    bounds = ScreenRect(40, 80, 1000, 180)
                )
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun keepsNumericEvidenceWhenOnlyReportingFollows() {
        val evidence = LocalCompletionRules.evaluate(
            task = "确认「Canvas 计数」为2，并在 finish 中报告当前计数",
            finishMessage = "当前 Canvas 计数为 2",
            observation = observation(
                testNode(
                    text = "Canvas 计数：2",
                    bounds = ScreenRect(40, 80, 1000, 180)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("numeric-confirmation", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }
    @Test
    fun confirmsANumericCountFromOcrWhenTheTreeIsOneFrameBehind() {
        val tree = observation(
            testNode(
                text = "列表点击次数（任意条目）：1",
                bounds = ScreenRect(40, 600, 1040, 660)
            )
        )
        val evidence = LocalCompletionRules.evaluate(
            task = "完成后确认页面上的列表点击次数为 2",
            finishMessage = "已点击列表条目 1 两次",
            observation = tree.copy(
                ocr = OcrObservation(
                    lines = listOf(
                        OcrLine(
                            text = "列表点击次数（任意条目）：2",
                            confidence = 0.99f,
                            bounds = ScreenRect(40, 600, 1040, 660)
                        )
                    )
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
    }
    private fun observation(vararg nodes: com.taskwork.phone.model.ScreenNode): AgentObservation =
        testObservation(nodes.toList())

    @Test
    fun confirmsAnEnabledSwitchFromItsLabelAndCheckedState() {
        val evidence = LocalCompletionRules.evaluate(
            task = "开启 Wi-Fi 开关",
            finishMessage = "已开启",
            observation = observation(
                testNode(
                    text = "Wi-Fi",
                    checkable = true,
                    checked = true,
                    clickable = true,
                    bounds = ScreenRect(80, 400, 1000, 500)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("toggle", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun confirmsADisabledSwitchFromItsLabelAndCheckedState() {
        val evidence = LocalCompletionRules.evaluate(
            task = "关闭蓝牙",
            finishMessage = "已关闭",
            observation = observation(
                testNode(
                    text = "蓝牙",
                    checkable = true,
                    checked = false,
                    clickable = true,
                    bounds = ScreenRect(80, 400, 1000, 500)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
    }

    @Test
    fun doesNotApproveASwitchWhoseStateDoesNotMatchTheTask() {
        val evidence = LocalCompletionRules.evaluate(
            task = "关闭蓝牙",
            finishMessage = "已关闭",
            observation = observation(
                testNode(
                    text = "蓝牙",
                    checkable = true,
                    checked = true,
                    clickable = true,
                    bounds = ScreenRect(80, 400, 1000, 500)
                )
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun refusesAmbiguousDuplicateSwitchLabels() {
        val evidence = LocalCompletionRules.evaluate(
            task = "开启蓝牙",
            finishMessage = "已开启",
            observation = observation(
                testNode(text = "蓝牙", checkable = true, checked = true),
                testNode(text = "蓝牙", checkable = true, checked = true)
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun confirmsTheFinalPageTitleOfAMultiStepNavigationTask() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开设置 然后点击 网络和互联网",
            finishMessage = "已进入网络和互联网",
            observation = observation(
                testNode(
                    text = "网络和互联网",
                    bounds = ScreenRect(60, 80, 1020, 180)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("destination", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun confirmsAVisibleTargetTextForAReadOnlyViewTask() {
        val evidence = LocalCompletionRules.evaluate(
            task = "查看电池用量",
            finishMessage = "已显示电池用量",
            observation = observation(
                testNode(
                    text = "电池用量",
                    bounds = ScreenRect(80, 900, 1000, 1000)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("visible-text", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun doesNotTreatTextInsideAnEditableSearchFieldAsVisibleEvidence() {
        val evidence = LocalCompletionRules.evaluate(
            task = "查看电池用量",
            finishMessage = "已显示",
            observation = observation(
                testNode(
                    text = "电池用量",
                    editable = true,
                    bounds = ScreenRect(80, 200, 1000, 300)
                )
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun confirmsASwitchWhoseLabelIsARowSibling() {
        val evidence = LocalCompletionRules.evaluate(
            task = "开启 Wi-Fi",
            finishMessage = "已开启",
            observation = observation(
                testNode(
                    text = "Wi-Fi",
                    bounds = ScreenRect(40, 400, 500, 480)
                ),
                testNode(
                    checkable = true,
                    checked = true,
                    clickable = true,
                    bounds = ScreenRect(900, 410, 1020, 470)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("toggle", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun refusesATaskWithAnUnprovenFollowUpAction() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开微信 然后发消息给张三",
            finishMessage = "已打开微信",
            observation = observation(
                testNode(text = "微信", bounds = ScreenRect(60, 80, 1020, 180))
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun confirmsAScrollTargetWhenItIsVisibleAndNothingFollows() {
        val evidence = LocalCompletionRules.evaluate(
            task = "向下滑动列表，直到列表条目 60 可见。不要点击按钮，不要输入文字。",
            finishMessage = "列表条目 60 已出现",
            observation = observation(
                testNode(text = "列表条目 60", bounds = ScreenRect(80, 900, 1000, 1000))
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("scroll-target", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun confirmsAScrollTargetWithOnlyReportingAndNegatedClausesAfterIt() {
        val evidence = LocalCompletionRules.evaluate(
            task = "连续向下滑动，直到列表条目 60 或到达列表底部。" +
                "不要点击「点击按钮」、不要长按、不要输入文字。" +
                "finish 时报告实际滑动次数和当前可见条目范围。",
            finishMessage = "已滑到列表条目 60",
            observation = observation(
                testNode(text = "列表条目 60", bounds = ScreenRect(80, 900, 1000, 1000))
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("scroll-target", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun confirmsAStructuredScrollTargetWithAlternativeBottomStop() {
        val evidence = LocalCompletionRules.evaluate(
            task = "目标：在这台 Android 手机上打开名为「TaskWork Demo Target」的应用" +
                "（包名 com.taskwork.demotarget），进入其主界面，完成一次可滚动列表的连续下滑浏览测试。\n\n" +
                "对象与条件：在主界面中定位提示文字为「下方为可滚动列表（滚动/滑动测试）」" +
                "的那个可滚动列表区域，只在该列表区域内向下滑动（上滑内容），连续重复滑动，" +
                "直到满足停止条件之一：出现列表条目 60，或列表已无法继续下滑（到达底部）。\n\n" +
                "执行边界（严格禁止）：\n- 不要点击「点击按钮」或任何按钮；\n- 不要输入任何文字。\n\n" +
                "需要记录并在 finish 中报告的实际结论：\n1. 实际执行的滑动次数；\n" +
                "2. 第一次滑动前可见的条目编号范围，以及最后一次滑动结束后可见的条目编号范围；\n" +
                "3. 是否到达列表底部（是/否）。",
            finishMessage = "已看到列表条目 60",
            observation = observation(
                testNode(text = "列表条目 60", bounds = ScreenRect(80, 900, 1000, 1000))
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("scroll-target", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun confirmsTheRealStructuredScrollTaskShape() {
        val evidence = LocalCompletionRules.evaluate(
            task = "在手机上打开名为「TaskWork Demo Target」的应用（包名 com.taskwork.demotarget），" +
                "进入其主界面。定位提示文案为「下方为可滚动列表（滚动/滑动测试）」的可滚动列表区域，" +
                "在该列表内连续向下滑动，直到看到列表条目 60 或到达列表底部为止。" +
                "执行边界：不要点击「点击按钮」，不要长按该区域，不要输入任何文字，只做滑动。" +
                "finish 时报告：实际滑动次数、首次滑动前可见的条目编号范围、" +
                "最后一次滑动后可见的条目编号范围，以及是否已到达列表底部（或是否已看到条目 60）。",
            finishMessage = "已看到列表条目 60",
            observation = observation(
                testNode(text = "列表条目 60", bounds = ScreenRect(80, 900, 1000, 1000))
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("scroll-target", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun confirmsTheSecondRealStructuredScrollTaskShape() {
        val evidence = LocalCompletionRules.evaluate(
            task = "在这台 Android 手机上打开名为「TaskWork Demo Target」的应用" +
                "（包名 com.taskwork.demotarget），进入其主界面。在主界面中定位提示文案为" +
                "「下方为可滚动列表（滚动/滑动测试）」的可滚动列表区域。执行边界：" +
                "只在该列表区域内连续向下滑动（手指从下往上滑，使内容向下滚动），" +
                "直到看到列表条目 60 或已到达列表底部（无法再向下滚动）为止；" +
                "全程不要点击「点击按钮」等任何按钮，不要长按该区域，不要输入任何文字，" +
                "也不要进行其他无关操作。滑动前先记录当前可见的列表条目编号范围，" +
                "每执行一次向下滑动计数一次，滑动后再次记录可见条目编号范围。" +
                "finish 时报告：实际执行的滑动次数、滑动前可见条目编号范围、" +
                "最后一次滑动后可见条目编号范围、是否看到条目 60、以及是否已到达列表底部。",
            finishMessage = "已看到列表条目 60",
            observation = observation(
                testNode(text = "列表条目 60", bounds = ScreenRect(80, 900, 1000, 1000))
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("scroll-target", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun refusesDestinationEvidenceForAClickThatRequiresACounterChange() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开 TaskWork Demo Target 并点击「点击按钮」，" +
                "使页面上的计数增加；完成后报告当前计数值。",
            finishMessage = "已点击按钮，计数为 1",
            observation = observation(
                testNode(
                    text = "点击按钮",
                    clickable = true,
                    bounds = ScreenRect(60, 80, 1020, 180)
                )
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun refusesDestinationEvidenceWhenTheClickedControlIsStillOnScreen() {
        val evidence = LocalCompletionRules.evaluate(
            task = "点击「点击按钮」，观察结果",
            finishMessage = "已点击按钮",
            observation = observation(
                testNode(
                    text = "点击按钮",
                    clickable = true,
                    bounds = ScreenRect(60, 80, 1020, 180)
                )
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun confirmsAClickThatLeavesItsControlAndReachesTheNamedPage() {
        val evidence = LocalCompletionRules.evaluate(
            task = "点击「网络和互联网」",
            finishMessage = "已进入网络和互联网",
            observation = observation(
                testNode(
                    text = "网络和互联网",
                    bounds = ScreenRect(60, 80, 1020, 180)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("destination", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun confirmsAClickDestinationWhenTheSourceRowRemainsInASplitPane() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开设置，然后点击「网络和互联网」",
            finishMessage = "已进入网络和互联网",
            observation = observation(
                testNode(
                    text = "网络和互联网",
                    clickable = true,
                    bounds = ScreenRect(0, 300, 680, 450)
                ),
                testNode(
                    text = "网络和互联网",
                    viewId = "android:id/title",
                    bounds = ScreenRect(700, 250, 1800, 400)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("destination", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }

    @Test
    fun refusesAScrollTargetWhenARealActionFollowsIt() {
        val evidence = LocalCompletionRules.evaluate(
            task = "滑动直到「列表条目 60」可见，然后点击它",
            finishMessage = "列表条目 60 已出现并点击",
            observation = observation(
                testNode(text = "列表条目 60", bounds = ScreenRect(80, 900, 1000, 1000))
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun refusesAScrollTargetThatIsOnlyInAnEditableField() {
        val evidence = LocalCompletionRules.evaluate(
            task = "滑动直到列表条目 60 可见",
            finishMessage = "列表条目 60 已出现",
            observation = observation(
                testNode(text = "列表条目 60", editable = true)
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun doesNotConfirmAScrollTargetThatIsNotVisible() {
        val evidence = LocalCompletionRules.evaluate(
            task = "滑动直到列表条目 60 可见",
            finishMessage = "已滑到底部",
            observation = observation(
                testNode(text = "列表条目 59")
            )
        )
        assertEquals(LocalCompletionEvidence.NotApplicable, evidence)
    }

    @Test
    fun confirmsAnEnglishScrollTarget() {
        val evidence = LocalCompletionRules.evaluate(
            task = "Swipe the list until item 60 is visible. Do not tap any button.",
            finishMessage = "Item 60 is visible",
            observation = observation(
                testNode(text = "item 60", bounds = ScreenRect(80, 900, 1000, 1000))
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("scroll-target", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }
    @Test
    fun confirmsTheExactListTaskWithAGenericAutoRepeatMessage() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开 TaskWork 操控测试目标，然后连续点击「列表条目 1」两次。" +
                "完成后确认最终页面上的列表点击次数（任意条目）为 2。",
            finishMessage = "用户要求的重复点击已全部完成，当前页面已满足末尾确认。",
            observation = observation(
                testNode(
                    text = "列表点击次数（任意条目）：2",
                    bounds = ScreenRect(40, 600, 1040, 660)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
    }
    @Test
    fun confirmsTheRenderedCheckWhenTheWrapperHasAnEarlierConfirmation() {
        val evidence = LocalCompletionRules.evaluate(
            task = "确认执行前检查为 1。打开 TaskWork 操控测试目标，然后连续点击" +
                "「列表条目 1」两次。完成后确认最终页面上的列表点击次数（任意条目）为 2。",
            finishMessage = "用户要求的重复点击已全部完成，当前页面已满足末尾确认。",
            observation = observation(
                testNode(
                    text = "列表点击次数（任意条目）：2",
                    bounds = ScreenRect(40, 600, 1040, 660)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("numeric-confirmation", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }
    @Test
    fun confirmsTheRoutedCounterParaphrase() {
        val evidence = LocalCompletionRules.evaluate(
            task = "在这台手机上打开 TaskWork 操控测试目标，找到「列表条目 1」连续点击两次。" +
                "读取并确认页面上显示的列表点击次数计数是否为 2。",
            finishMessage = "用户要求的重复点击已全部完成。",
            observation = observation(
                testNode(
                    text = "列表点击次数（任意条目）：2",
                    bounds = ScreenRect(40, 600, 1040, 660)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("numeric-confirmation", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }
    @Test
    fun confirmsThePronounCounterParaphrase() {
        val task = "在手机的 TaskWork 中打开“操控测试目标”页面，找到「列表条目 1」，连续点击两次；随后读取页面上显示的列表点击次数，确认其是否为 2。"
        val summary = LocalCompletionRules.numericConfirmationSummary(task)
        assertTrue(summary, summary.contains("列表点击次数=2"))
    }

    @Test
    fun confirmsTheJudgedCounterParaphrase() {
        val task = "打开测试 App，进入“操控测试目标”页面，找到「列表条目 1」，连续点击两次；读取页面上显示的“列表点击次数”数值及其变化，判断其是否等于 2。"
        val summary = LocalCompletionRules.numericConfirmationSummary(task)
        assertTrue(summary, summary.contains("列表点击次数=2"))
    }

    @Test
    fun confirmsTheExplicitAnswerCounterParaphrase() {
        val task = "记录其实际显示值。最终交付结论：明确回答列表点击次数是否为 2；若不是 2，说明实际读数以及可能的原因。"
        val summary = LocalCompletionRules.numericConfirmationSummary(task)
        assertTrue(summary, summary.contains("列表点击次数=2"))
    }

    @Test
    fun confirmsTheReportedPronounCounterParaphrase() {
        val task = "打开「TaskWork Demo」，在列表中找到「列表条目 1」，连续点击两次。随后读取「列表点击次数」当前显示值。最终明确报告：实际读取到的点击次数数值是多少，以及它是否等于 2。"
        val summary = LocalCompletionRules.numericConfirmationSummary(task)
        assertTrue(summary, summary.contains("列表点击次数=2"))
    }

    @Test
    fun confirmsTheQuotedEquivalentCounterParaphrase() {
        val task = "在这台 Android 手机上打开测试 App，进入其中的“操控测试目标”页面；在该页面找到「列表条目 1」，对同一条目连续点击两次；随后读取页面上显示的“列表点击次数”或等价计数字段的数值，确认其是否正好为 2。"
        val summary = LocalCompletionRules.numericConfirmationSummary(task)
        assertTrue(summary, summary.contains("列表点击次数=2"))
    }

    @Test
    fun confirmsTheReferentialCounterParaphrase() {
        val evidence = LocalCompletionRules.evaluate(
            task = "打开 TaskWork 的“操控测试目标”页面，在页面中找到「列表条目 1」，" +
                "对其连续点击两次；随后读取页面上显示的列表点击次数计数，" +
                "确认并汇报该次数是否为 2。",
            finishMessage = "用户要求的重复点击已全部完成。",
            observation = observation(
                testNode(
                    text = "列表点击次数（任意条目）：2",
                    bounds = ScreenRect(40, 600, 1040, 660)
                )
            )
        )
        assertTrue(evidence is LocalCompletionEvidence.Confirmed)
        assertEquals("numeric-confirmation", (evidence as LocalCompletionEvidence.Confirmed).rule)
    }}
