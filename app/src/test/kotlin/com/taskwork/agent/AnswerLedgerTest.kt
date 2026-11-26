package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerLedgerTest {

    @Test
    fun recordsAnswersInOrder() {
        val ledger = AnswerLedger()
        ledger.record("第1题 12+7=?", "19", "high")
        ledger.record("第2题 哪个是偶数？", "B", "low")

        val entries = ledger.snapshot()
        assertEquals(2, entries.size)
        assertEquals("19", entries[0].answer)
        assertEquals("high", entries[0].confidence)
        assertFalse(entries[0].isLowConfidence)
        assertTrue(entries[1].isLowConfidence)
    }

    @Test
    fun reRecordingTheSameQuestionReplacesInsteadOfDuplicating() {
        val ledger = AnswerLedger()
        ledger.record("第3题 求面积", "12")
        ledger.record("3", "14")

        assertEquals(1, ledger.size)
        assertEquals("14", ledger.snapshot().single().answer)
    }

    @Test
    fun numberedQuestionKeysRecogniseCommonFormats() {
        assertEquals("n:3", AnswerLedger.questionKey("第3题"))
        assertEquals("n:3", AnswerLedger.questionKey("第 3 题 12+7"))
        assertEquals("n:4", AnswerLedger.questionKey("4. 填空"))
        assertEquals("n:5", AnswerLedger.questionKey("５"))
        assertEquals("q:12+7=?", AnswerLedger.questionKey("12+7=?"))
    }

    @Test
    fun mergeKeepsOrderAndReplacesMatchingAnswer() {
        val first = AnswerEntry("第1题", "A")
        val second = AnswerEntry("第2题", "B")
        val merged = AnswerLedger.merge(listOf(first, second), AnswerEntry("1", "C"))

        assertEquals(2, merged.size)
        assertEquals("C", merged[0].answer)
        assertEquals("B", merged[1].answer)
    }

    @Test
    fun lowConfidenceAppearsInSummaryAndPromptSection() {
        val ledger = AnswerLedger()
        ledger.record("第1题 选择", "B", "low")

        assertTrue(ledger.summary().contains("低置信度"))
        assertTrue(ledger.summary().contains("第1题 选择 → B"))
        assertTrue(ledger.promptSection().contains("不代表已经成功输入"))
    }

    @Test
    fun oldestEntryIsEvictedWhenTheLedgerIsFull() {
        val ledger = AnswerLedger(maxEntries = 2)
        ledger.record("1", "A")
        ledger.record("2", "B")
        ledger.record("3", "C")

        assertEquals(listOf("2", "3"), ledger.snapshot().map { it.question })
    }
    @Test
    fun restoreSeedsSavedAnswersAndSkipsBlankOnes() {
        val ledger = AnswerLedger()
        ledger.restore(
            listOf(
                AnswerEntry("第1题", "A"),
                AnswerEntry("第2题", " "),
                AnswerEntry("第3题", "C")
            )
        )
        assertEquals(2, ledger.size)
        assertEquals(listOf("第1题", "第3题"), ledger.snapshot().map { it.question })
    }

}
