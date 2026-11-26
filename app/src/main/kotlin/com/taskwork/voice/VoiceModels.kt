package com.taskwork.voice

/** How the user's speech is turned into text. */
enum class VoiceInputMode(val label: String, val summary: String) {
    OFFLINE("离线", "内置 Vosk 中文模型，不联网，隐私最好"),
    SYSTEM("系统", "调用手机自带识别服务，质量取决于厂商"),
    AUTO("自动", "优先本地模型，失败时回退系统识别");

    companion object {
        fun fromName(name: String?): VoiceInputMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class VoicePhase { IDLE, PREPARING, LISTENING, ERROR }

/** Everything the chat screen needs to draw the microphone panel. */
data class VoiceUiState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val partial: String = "",
    val message: String = "",
    val engineLabel: String = "",
    val level: Float = 0f
) {
    val active: Boolean
        get() = phase == VoicePhase.PREPARING || phase == VoicePhase.LISTENING
}

enum class VoiceModelStatus { UNKNOWN, PREPARING, READY, FAILED }

/**
 * Vosk emits Chinese as space-separated tokens ("打开 微信 找到 作业"). Writing that into the
 * composer looks broken, so spaces between CJK characters are removed while spaces between
 * Latin words are kept.
 */
object VoiceTextNormalizer {

    private val spacing = Regex("\\s+")
    private val cjkGap = Regex(
        "(?<=[\\u3000-\\u303f\\u3400-\\u9fff\\uff00-\\uffef])\\s+" +
            "(?=[\\u3000-\\u303f\\u3400-\\u9fff\\uff00-\\uffef])"
    )
    private val latinPunctuationGap = Regex("(?<=[\\u4e00-\\u9fff])\\s+(?=[,.;:!?])")

    fun normalize(raw: String): String {
        var text = raw.replace('\n', ' ').replace(spacing, " ").trim()
        // A few passes handle alternating tokens such as "打开 微信 搜索".
        repeat(4) { text = text.replace(cjkGap, "") }
        text = text.replace(latinPunctuationGap, "")
        return text.trim()
    }
}

/**
 * Converts an assistant reply into something worth reading aloud: no markdown syntax, no code
 * blocks, no raw URLs, and a hard length cap so a long answer does not hold the speaker for
 * minutes.
 */
object SpeakText {

    private val fenced = Regex("```[\\s\\S]*?```")
    private val image = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val inlineCode = Regex("`([^`]+)`")
    private val html = Regex("<[^>]+>")
    private val heading = Regex("(?m)^\\s{0,3}#{1,6}\\s*")
    private val quote = Regex("(?m)^\\s{0,3}>\\s?")
    private val bullet = Regex("(?m)^\\s{0,3}[-*+]\\s+")
    private val ordered = Regex("(?m)^\\s{0,3}\\d+[.)]\\s+")
    private val emphasis = Regex("(\\*\\*|__|~~|\\*|_)")
    private val spaces = Regex("[ \\t]+")
    private val breaks = Regex("\\n{2,}")

    fun plain(markdown: String, maxChars: Int = 600): String {
        if (markdown.isBlank()) return ""
        var text = markdown
        text = text.replace(fenced, "，代码略。")
        text = text.replace(image, "$1")
        text = text.replace(link, "$1")
        text = text.replace(inlineCode, "$1")
        text = text.replace(html, "")
        text = text.replace(heading, "")
        text = text.replace(quote, "")
        text = text.replace(bullet, "")
        text = text.replace(ordered, "")
        text = text.replace(emphasis, "")
        text = text.replace(spaces, " ")
        text = text.replace(breaks, "\n")
        // A newline is a pause in print, but TTS treats a bare line break as a hard stop;
        // a single space keeps the sentence flowing.
        text = text.replace('\n', ' ')
        text = text.replace(spaces, " ").trim()
        if (text.length <= maxChars) return text
        val cut = text.take(maxChars)
        val boundary = maxOf(
            cut.lastIndexOf('。'), cut.lastIndexOf('！'), cut.lastIndexOf('？'),
            cut.lastIndexOf('\n'), cut.lastIndexOf('.')
        )
        val body = if (boundary > maxChars / 3) cut.take(boundary + 1) else cut
        return body.trimEnd() + "……"
    }
}
