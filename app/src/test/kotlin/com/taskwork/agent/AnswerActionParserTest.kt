package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AnswerActionParserTest {

    @Test
    fun parsesNoteAnswer() {
        val action = AgentActionParser.parse(
            """{"action":"note_answer","question":"第3题 12+7=?","answer":"19","confidence":"high"}"""
        ) as AgentAction.NoteAnswer

        assertEquals("第3题 12+7=?", action.question)
        assertEquals("19", action.answer)
        assertEquals("high", action.confidence)
    }

    @Test
    fun noteAnswerCanShareABatchWithInputTextAndFinish() {
        val actions = AgentActionParser.parseBatch(
            """{"actions":[
                {"action":"note_answer","question":"1","answer":"B"},
                {"action":"input_text","element_id":2,"text":"B"},
                {"action":"finish","message":"完成"}
            ]}"""
        )

        assertTrue(actions[0] is AgentAction.NoteAnswer)
        assertTrue(actions[1] is AgentAction.InputText)
        assertTrue(actions[2] is AgentAction.Finish)
    }

    @Test
    fun noteAnswerAfterFinishIsRejected() {
        try {
            AgentActionParser.parseBatch(
                """{"actions":[
                    {"action":"finish","message":"完成"},
                    {"action":"note_answer","question":"1","answer":"B"}
                ]}"""
            )
            fail("finish must stay last")
        } catch (e: AgentActionParseException) {
            assertTrue(e.message.orEmpty().contains("finish"))
        }
    }

    @Test
    fun noteAnswerRequiresQuestionAndAnswer() {
        try {
            AgentActionParser.parse("""{"action":"note_answer","answer":"B"}""")
            fail("missing question must fail")
        } catch (e: AgentActionParseException) {
            assertTrue(e.message.orEmpty().contains("question"))
        }
    }
}
