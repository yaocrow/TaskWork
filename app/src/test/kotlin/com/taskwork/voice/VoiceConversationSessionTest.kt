package com.taskwork.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceConversationSessionTest {

    @Test
    fun `starts listening`() {
        val session = VoiceConversationSession()
        session.start()
        assertEquals(VoiceConversationPhase.LISTENING, session.state.phase)
        assertTrue(session.state.active)
        assertTrue(session.state.listening)
    }

    @Test
    fun `blank final asks the user to repeat without sending`() {
        val session = VoiceConversationSession()
        session.start()

        val shouldSend = session.onFinal("")

        assertFalse(shouldSend)
        assertEquals(VoiceConversationPhase.LISTENING, session.state.phase)
        assertEquals(1, session.state.emptyTurns)
        assertTrue(session.state.message.contains("再说一次"))
    }

    @Test
    fun `three blank finals stop the loop`() {
        val session = VoiceConversationSession(maxEmptyTurns = 3)
        session.start()

        assertFalse(session.onFinal(""))
        assertFalse(session.onFinal(" "))
        assertFalse(session.onFinal(""))

        assertEquals(VoiceConversationPhase.ERROR, session.state.phase)
        assertTrue(session.state.message.contains("3 次"))
    }

    @Test
    fun `usable final clears misses and requests a send`() {
        val session = VoiceConversationSession()
        session.start()
        session.onFinal("")
        session.onFinal("")

        assertTrue(session.onFinal("打开设置"))

        assertEquals(VoiceConversationPhase.THINKING, session.state.phase)
        assertEquals(0, session.state.emptyTurns)
        assertTrue(session.state.active)
    }

    @Test
    fun `reply ready moves to speaking and successful playback reopens listening`() {
        val session = VoiceConversationSession()
        session.start()
        session.onFinal("你好")

        assertTrue(session.onReplyReady())
        assertEquals(VoiceConversationPhase.SPEAKING, session.state.phase)

        assertTrue(session.onPlaybackFinished(success = true))
        assertEquals(VoiceConversationPhase.LISTENING, session.state.phase)
        assertTrue(session.state.listening)
    }

    @Test
    fun `failed playback pauses instead of silently re-listening`() {
        val session = VoiceConversationSession()
        session.start()
        session.onFinal("你好")
        session.onReplyReady()

        assertFalse(session.onPlaybackFinished(success = false))
        assertEquals(VoiceConversationPhase.ERROR, session.state.phase)
        assertTrue(session.state.message.contains("朗读"))
    }

    @Test
    fun `reply without speakable text stops the loop`() {
        val session = VoiceConversationSession()
        session.start()
        session.onFinal("列出文件")

        session.onReplyUnavailable()

        assertEquals(VoiceConversationPhase.ERROR, session.state.phase)
        assertTrue(session.state.message.contains("没有可朗读"))
    }

    @Test
    fun `engine error records the reason and keeps it visible until stop`() {
        val session = VoiceConversationSession()
        session.start()

        session.onError("麦克风被其他应用占用")

        assertEquals(VoiceConversationPhase.ERROR, session.state.phase)
        assertEquals("麦克风被其他应用占用", session.state.message)
        assertTrue(session.state.active)
    }

    @Test
    fun `stop resets the session and ignores late playback`() {
        val session = VoiceConversationSession()
        session.start()
        session.onFinal("你好")
        session.onReplyReady()

        session.stop()

        assertEquals(VoiceConversationPhase.OFF, session.state.phase)
        assertFalse(session.state.active)
        assertFalse(session.onPlaybackFinished(success = true))
    }

    @Test
    fun `reply ready is ignored outside a pending answer`() {
        val session = VoiceConversationSession()
        session.start()

        assertFalse(session.onReplyReady())
        assertEquals(VoiceConversationPhase.LISTENING, session.state.phase)
    }
}
