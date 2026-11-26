package com.taskwork.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRedactorTest {

    @Test
    fun hidesPhoneEmailAndMainlandId() {
        val input = "联系 13812345678，邮箱 ada@example.com，身份证 11010119900307123X。"
        val output = MessageRedactor.redact(input)
        assertTrue(output.contains(MessageRedactor.PHONE_MASK))
        assertTrue(output.contains(MessageRedactor.EMAIL_MASK))
        assertTrue(output.contains(MessageRedactor.ID_MASK))
        assertFalse(output.contains("13812345678"))
        assertFalse(output.contains("ada@example.com"))
        assertFalse(output.contains("11010119900307123X"))
    }

    @Test
    fun hidesCommonApiKeyShapes() {
        val input = """
            OpenAI: sk-abcdefghijklmnopqrstuvwxyz123456
            GitHub: ghp_abcdefghijklmnopqrstuvwxyz123456
            Google: AIzaSyA1234567890abcdefghijklmnopqrstuv
            Header: Bearer abcdefghijklmnopqrstuvwxyz.123456
            config: api_key = "abcdefgh12345678"
        """.trimIndent()
        val output = MessageRedactor.redact(input)
        assertFalse(output.contains("sk-abcdefghijklmnopqrstuvwxyz123456"))
        assertFalse(output.contains("ghp_abcdefghijklmnopqrstuvwxyz123456"))
        assertFalse(output.contains("AIzaSyA1234567890abcdefghijklmnopqrstuv"))
        assertFalse(output.contains("abcdefghijklmnopqrstuvwxyz.123456"))
        assertFalse(output.contains("\"abcdefgh12345678\""))
        assertTrue(output.contains("Bearer ${MessageRedactor.SECRET_MASK}"))
        assertTrue(output.contains("api_key= ${MessageRedactor.SECRET_MASK}"))
    }

    @Test
    fun hidesPasswordsAwsKeysAndJwts() {
        val input = """
            password = "MyPassw0rd!"
            AWS_ACCESS_KEY_ID=AKIAIOSFODNN7EXAMPLE
            authorization: eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature123456
        """.trimIndent()
        val output = MessageRedactor.redact(input)
        assertFalse(output.contains("MyPassw0rd!"))
        assertFalse(output.contains("AKIAIOSFODNN7EXAMPLE"))
        assertFalse(output.contains("signature123456"))
        assertTrue(output.contains(MessageRedactor.SECRET_MASK))
    }

    @Test
    fun leavesOrdinaryTextAndCodeAlone() {
        val input = "fun token() = 42\n手机号不是 12345678901，短 key 是 abcdefgh。"
        assertEquals(input, MessageRedactor.redact(input))
        assertFalse(MessageRedactor.hasSensitive(input))
    }

    @Test
    fun detectsSensitiveContentWithoutChangingIt() {
        assertTrue(MessageRedactor.hasSensitive("电话 13912345678"))
        assertEquals(
            "电话 ${MessageRedactor.PHONE_MASK}",
            MessageRedactor.redact("电话 13912345678")
        )
    }
}
