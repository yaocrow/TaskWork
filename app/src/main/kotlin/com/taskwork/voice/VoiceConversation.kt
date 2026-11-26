package com.taskwork.voice

/**
 * The lifecycle of a hands-free voice conversation:
 *
 *   LISTENING -> THINKING -> SPEAKING -> LISTENING -> ...
 *
 * The class is deliberately free of Android types. [ChatViewModel] owns the microphone and
 * the text-to-speech engine, but every decision about "send this utterance", "listen again"
 * or "stop the loop" is made here so it can be tested on a plain JVM.
 */
enum class VoiceConversationPhase { OFF, LISTENING, THINKING, SPEAKING, ERROR }

data class VoiceConversationState(
    val phase: VoiceConversationPhase = VoiceConversationPhase.OFF,
    val emptyTurns: Int = 0,
    val message: String = ""
) {
    /** True while the loop still has work to do, including an error that needs acknowledging. */
    val active: Boolean
        get() = phase != VoiceConversationPhase.OFF

    val listening: Boolean
        get() = phase == VoiceConversationPhase.LISTENING
}

class VoiceConversationSession(private val maxEmptyTurns: Int = 3) {

    var state: VoiceConversationState = VoiceConversationState()
        private set

    /** Starts a fresh loop. A previous error or turn counter is discarded. */
    fun start() {
        state = VoiceConversationState(phase = VoiceConversationPhase.LISTENING)
    }

    /**
     * Called once a recogniser returns its final transcript.
     *
     * @return true when the transcript is usable and should be sent as a chat message.
     *         False means the caller should either listen again (blank but under the limit)
     *         or stop because [state] has moved to ERROR.
     */
    fun onFinal(text: String): Boolean {
        if (!state.active) return false
        if (text.isBlank()) {
            val emptyTurns = state.emptyTurns + 1
            if (emptyTurns >= maxEmptyTurns) {
                state = state.copy(
                    phase = VoiceConversationPhase.ERROR,
                    emptyTurns = emptyTurns,
                    message = "连续 $maxEmptyTurns 次没有听清，连续对话已暂停。点击麦克风可以重新开始。"
                )
            } else {
                state = state.copy(
                    phase = VoiceConversationPhase.LISTENING,
                    emptyTurns = emptyTurns,
                    message = "没有听清，请再说一次。"
                )
            }
            return false
        }
        state = VoiceConversationState(phase = VoiceConversationPhase.THINKING)
        return true
    }

    /** The assistant's answer is ready and is about to be read aloud. */
    fun onReplyReady(): Boolean {
        if (state.phase != VoiceConversationPhase.THINKING) return false
        state = state.copy(phase = VoiceConversationPhase.SPEAKING, message = "")
        return true
    }

    /** The reply arrived but had nothing that a TTS voice could pronounce. */
    fun onReplyUnavailable(message: String = "本轮回复没有可朗读的内容，连续对话已暂停。") {
        if (!state.active) return
        state = state.copy(phase = VoiceConversationPhase.ERROR, message = message)
    }

    /**
     * The TTS engine reports the end of the spoken reply.
     *
     * @return true when the microphone should be opened again for the next turn.
     */
    fun onPlaybackFinished(success: Boolean): Boolean {
        if (state.phase != VoiceConversationPhase.SPEAKING &&
            state.phase != VoiceConversationPhase.THINKING
        ) {
            return false
        }
        return if (success) {
            state = state.copy(phase = VoiceConversationPhase.LISTENING, message = "")
            true
        } else {
            state = state.copy(
                phase = VoiceConversationPhase.ERROR,
                message = "系统朗读未能完成，连续对话已暂停。"
            )
            false
        }
    }

    fun onError(message: String) {
        if (!state.active) return
        state = state.copy(
            phase = VoiceConversationPhase.ERROR,
            message = message.ifBlank { "连续对话已暂停。" }
        )
    }

    fun stop() {
        state = VoiceConversationState()
    }
}
