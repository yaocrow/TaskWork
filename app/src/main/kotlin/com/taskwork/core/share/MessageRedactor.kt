package com.taskwork.core.share

/**
 * Local-only redaction for sharing a single message. It deliberately runs before any text
 * leaves the app and never sends the original alongside the redacted copy.
 *
 * The patterns are conservative: they target complete phone numbers, e-mail addresses,
 * mainland ID numbers and the most common API-key shapes. They are a privacy aid, not a
 * guarantee that every secret in arbitrary prose is found.
 */
object MessageRedactor {

    const val PHONE_MASK = "[手机号已隐藏]"
    const val EMAIL_MASK = "[邮箱已隐藏]"
    const val ID_MASK = "[身份证号已隐藏]"
    const val SECRET_MASK = "[密钥已隐藏]"

    private val email = Regex(
        """[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}"""
    )
    private val mainlandId = Regex(
        """(?<![0-9A-Za-z])\d{17}[\dXx](?![0-9A-Za-z])"""
    )
    private val phone = Regex(
        """(?<!\d)(?:\+?86[\s\-]?)?1[3-9]\d{9}(?!\d)"""
    )
    private val bearer = Regex(
        """\b(Bearer)\s+[A-Za-z0-9._~+/=\-]{12,}""",
        RegexOption.IGNORE_CASE
    )
    private val openAiKey = Regex("""\bsk-[A-Za-z0-9_\-]{12,}\b""")
    private val githubKey = Regex("""\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}\b""")
    private val googleKey = Regex("""\bAIza[0-9A-Za-z_\-]{30,}\b""")
    private val awsKey = Regex("""\bAKIA[0-9A-Z]{16}\b""")
    private val jwt = Regex(
        """\beyJ[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\b"""
    )
    private val assignment = Regex(
        """(?i)\b(api[_-]?key|access[_-]?token|client[_-]?secret|password|passwd|pwd|secret|token)\s*[:=]\s*(['"]?)([^'"\s,;]{8,})\2"""
    )

    fun redact(text: String): String {
        var result = text
        result = email.replace(result, EMAIL_MASK)
        result = mainlandId.replace(result, ID_MASK)
        result = phone.replace(result, PHONE_MASK)
        result = bearer.replace(result) { match ->
            "${match.groupValues[1]} $SECRET_MASK"
        }
        result = openAiKey.replace(result, SECRET_MASK)
        result = githubKey.replace(result, SECRET_MASK)
        result = googleKey.replace(result, SECRET_MASK)
        result = awsKey.replace(result, SECRET_MASK)
        result = jwt.replace(result, SECRET_MASK)
        result = assignment.replace(result) { match ->
            "${match.groupValues[1]}= $SECRET_MASK"
        }
        return result
    }

    /** Lets the share dialog tell the user whether turning redaction on will change anything. */
    fun hasSensitive(text: String): Boolean = redact(text) != text
}
