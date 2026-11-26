package com.taskwork.ai.provider

/**
 * Bounds the conversation context sent to the model.
 *
 * Without a window the app re-sent the *entire* history on every turn: token cost grew
 * linearly with the conversation and long chats eventually exceeded the model's context
 * window, producing hard 400s that looked like random failures.
 *
 * Rules:
 *  - system prompts are always kept (they carry the persona/instructions);
 *  - the newest turns win: messages are taken from the end until the character budget is
 *    exhausted;
 *  - the very last message (the user's current turn) is always included, truncated only if
 *    it alone exceeds the budget.
 *
 * Character count is a cheap, model-agnostic proxy for tokens (~1 token per 2 CJK chars,
 * ~1 per 4 English chars); the default budget is deliberately conservative.
 */
object ChatHistoryWindow {

    const val DEFAULT_MAX_CHARS = 12_000

    fun take(
        messages: List<ChatMessage>,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): List<ChatMessage> {
        if (messages.isEmpty()) return emptyList()
        if (maxChars <= 0) return listOf(messages.last())

        val systems = messages.filter { it.role == ChatRole.SYSTEM }
        val conversational = messages.filter { it.role != ChatRole.SYSTEM }

        val systemBudget = maxChars / 4
        var systemUsed = 0
        val keptSystems = ArrayList<ChatMessage>()
        for (system in systems) {
            val cost = system.content.length
            if (systemUsed + cost > systemBudget && keptSystems.isNotEmpty()) break
            keptSystems += system
            systemUsed += cost
        }

        var remaining = maxChars - systemUsed
        val keptTail = ArrayList<ChatMessage>()
        for (index in conversational.indices.reversed()) {
            val message = conversational[index]
            val cost = message.content.length
            val isLast = keptTail.isEmpty()
            when {
                cost <= remaining -> {
                    keptTail.add(0, message)
                    remaining -= cost
                }
                isLast -> {
                    // The current turn must never be dropped; clip it instead.
                    keptTail.add(0, message.copy(content = message.content.take(remaining)))
                    remaining = 0
                }
                else -> break
            }
            if (remaining <= 0) break
        }

        if (keptSystems.isEmpty() && keptTail.isEmpty()) return listOf(messages.last())
        return keptSystems + keptTail
    }
}
