package com.taskwork.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ContinuationTextTest {

    @Test
    fun repeatedPrefixIsNotDuplicated() {
        val prefix = "这一步先确认设备状态，再读取屏幕内容，然后给出下一步动作。"
        val addition = "$prefix\n接下来只补充后半段。"
        assertEquals(
            "$prefix\n接下来只补充后半段。",
            ContinuationText.merge(prefix, addition)
        )
    }

    @Test
    fun longestTailOverlapIsMerged() {
        val prefix = "Alpha beta gamma delta epsilon zeta eta theta."
        val addition = "epsilon zeta eta theta. Then a new sentence follows."
        assertEquals(
            "Alpha beta gamma delta epsilon zeta eta theta. Then a new sentence follows.",
            ContinuationText.merge(prefix, addition)
        )
    }

    @Test
    fun unrelatedAdditionIsKept() {
        assertEquals(
            "前面已经输出了一半。新的内容从这里开始。",
            ContinuationText.merge("前面已经输出了一半。", "新的内容从这里开始。")
        )
    }

    @Test
    fun shortCoincidenceIsNotTreatedAsRepetition() {
        assertEquals("abcabc def", ContinuationText.merge("abc", "abc def"))
    }

    @Test
    fun emptySidesAreHandled() {
        assertEquals("only", ContinuationText.merge("", "only"))
        assertEquals("only", ContinuationText.merge("only", ""))
        assertEquals("", ContinuationText.merge("", ""))
    }
}
