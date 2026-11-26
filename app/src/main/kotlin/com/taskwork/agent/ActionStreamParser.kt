package com.taskwork.agent

/**
 * Finds complete action objects inside a partially received model reply.
 *
 * The normal action protocol is one JSON object containing an optional `actions` array:
 * `{"thought":"...","actions":[{"action":"click",...},{"action":"wait",...}]}`. While the
 * array is still arriving, the first element is already a complete, executable object.
 * This parser returns every complete element it can see without waiting for the closing
 * bracket. It never guesses at incomplete JSON: a candidate that does not parse through
 * [AgentActionParser] is ignored.
 */
object ActionStreamParser {

    data class Ready(val action: AgentAction, val raw: String)

    private val ACTION_ARRAY = Regex("\"actions\"\\s*:\\s*\\[")

    fun findReady(buffer: String): List<Ready> {
        if (buffer.isBlank()) return emptyList()
        val array = ACTION_ARRAY.find(buffer)
        return if (array != null) {
            readArray(buffer, array.range.last + 1)
        } else {
            readSingleObject(buffer)
        }
    }

    private fun readArray(buffer: String, from: Int): List<Ready> {
        val result = ArrayList<Ready>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        var i = from
        while (i < buffer.length) {
            val c = buffer[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                i++
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = i
                    depth++
                }
                '}' -> {
                    if (depth > 0) depth--
                    if (depth == 0 && start >= 0) {
                        parseOne(buffer.substring(start, i + 1))?.let(result::add)
                        start = -1
                    }
                }
                ']' -> if (depth == 0) return result
            }
            i++
        }
        return result
    }

    private fun readSingleObject(buffer: String): List<Ready> {
        val start = buffer.indexOf('{')
        if (start < 0) return emptyList()
        var depth = 0
        var inString = false
        var escaped = false
        var i = start
        while (i < buffer.length) {
            val c = buffer[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                i++
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return parseOne(buffer.substring(start, i + 1))
                            ?.let { listOf(it) }
                            .orEmpty()
                    }
                }
            }
            i++
        }
        return emptyList()
    }

    private fun parseOne(raw: String): Ready? {
        val spec = runCatching { AgentActionParser.parseSpec(raw) }.getOrNull() ?: return null
        val action = spec.actions.singleOrNull() ?: return null
        return Ready(action, raw)
    }
}