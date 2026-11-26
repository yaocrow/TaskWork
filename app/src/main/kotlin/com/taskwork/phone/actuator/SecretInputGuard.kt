package com.taskwork.phone.actuator

/**
 * Decides whether an editable node is a secret field (password / verification code /
 * payment credential) that must not be auto-filled, and whether displayed text itself is a
 * credential that must be masked before it leaves the device.
 *
 * The platform [isPassword] flag always wins. For custom fields, matching is token-aware
 * rather than a raw substring check: resource ids such as `et_password`, `otpInput` and
 * `card_number` are recognised, while ordinary words such as "spinner" are not mistaken for
 * a PIN field.
 */
object SecretInputGuard {

    /** Fields that may never be auto-filled. */
    private val FIELD_KEYWORDS = listOf(
        "password", "passwd", "passcode", "pin", "captcha", "otp", "cvv", "cvc",
        "verify", "verification", "verification code", "one-time code", "security code",
        "card number", "credit card", "bank card",
        "密码", "验证码", "动态码", "校验码", "支付", "支付密码", "口令",
        "银行卡", "卡号", "安全码", "身份证", "身份证号"
    )

    /**
     * Narrower set for displayed credential text (an OTP shown in a TextView, a
     * "your password is..." dialog). The generic "支付" label is deliberately excluded so
     * ordinary "支付方式" labels are not blacked out.
     */
    private val DISPLAY_KEYWORDS = listOf(
        "password", "passwd", "passcode", "pin", "captcha", "otp", "cvv", "cvc",
        "verification code", "one-time code", "security code",
        "card number", "credit card", "bank card",
        "密码", "验证码", "动态码", "校验码", "支付密码", "口令", "银行卡", "卡号", "安全码", "身份证号"
    )

    fun isSecret(
        isPassword: Boolean,
        viewId: String?,
        hintText: String?,
        text: String?,
        description: String?
    ): Boolean {
        if (isPassword) return true
        return matches(FIELD_KEYWORDS, viewId, hintText, text, description)
    }

    fun isSensitiveDisplay(
        viewId: String?,
        hintText: String?,
        text: String?,
        description: String?
    ): Boolean {
        // A resource id or hint that names a credential field is always sensitive, even when
        // the value itself is not visible in the accessibility tree.
        if (matches(FIELD_KEYWORDS, viewId, hintText, null, null)) return true

        val visible = listOfNotNull(text, description)
            .joinToString(" ")
            .trim()
        if (visible.isEmpty()) return false
        val normalized = normalize(visible)
        val namesCredential = DISPLAY_KEYWORDS.any {
            containsKeyword(normalized, normalize(it))
        }
        if (!namesCredential) return false

        // A bare label such as "忘记密码" is navigation, not a credential value. Masking it
        // would hide an ordinary button from the model. Require either a digit run (OTP, card
        // number) or a key/value separator ("密码：abc") before treating text as a secret.
        return DIGIT_RUN.containsMatchIn(visible) || VALUE_SEPARATOR.containsMatchIn(visible)
    }

    private fun matches(
        keywords: List<String>,
        viewId: String?,
        hintText: String?,
        text: String?,
        description: String?
    ): Boolean {
        val haystack = normalize(
            listOfNotNull(viewId, hintText, text, description).joinToString(" ")
        )
        if (haystack.isEmpty()) return false
        return keywords.any { keyword -> containsKeyword(haystack, normalize(keyword)) }
    }

    /**
     * Splits camelCase and punctuation so `otpInput`, `et_password` and `card-number` are
     * comparable as words. Non-Latin scripts are kept intact so Chinese hints still work.
     */
    private fun normalize(value: String): String =
        value
            .replace(CAMEL_BOUNDARY, "$1 $2")
            .lowercase()
            .replace(NON_WORD, " ")
            .trim()

    private fun containsKeyword(haystack: String, keyword: String): Boolean {
        if (keyword.isEmpty()) return false
        // Chinese keywords and multi-word phrases are matched as a contiguous phrase.
        if (keyword.contains(' ') || keyword.any { it.code > 127 }) {
            return haystack.contains(keyword)
        }
        return haystack.split(' ').any { token ->
            token == keyword ||
                (token.length > keyword.length && token.startsWith(keyword) &&
                    token.drop(keyword.length).all { it.isDigit() }) ||
                (keyword.length >= 5 && token.startsWith(keyword))
        }
    }

    private val DIGIT_RUN = Regex("\\d{4,}")
    private val VALUE_SEPARATOR = Regex("[:：=]\\s*\\S")
    private val CAMEL_BOUNDARY = Regex("([a-z0-9])([A-Z])")
    private val NON_WORD = Regex("[^a-z0-9\\u4e00-\\u9fff]+")
}
