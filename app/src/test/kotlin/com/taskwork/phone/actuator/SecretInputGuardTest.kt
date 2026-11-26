package com.taskwork.phone.actuator

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretInputGuardTest {

    @Test
    fun platformPasswordFlagIsSecret() {
        assertTrue(
            SecretInputGuard.isSecret(
                isPassword = true,
                viewId = null,
                hintText = null,
                text = null,
                description = null
            )
        )
    }

    @Test
    fun passwordResourceIdIsSecret() {
        assertTrue(
            SecretInputGuard.isSecret(
                isPassword = false,
                viewId = "com.example:id/et_password",
                hintText = null,
                text = null,
                description = null
            )
        )
    }

    @Test
    fun chineseCaptchaHintIsSecret() {
        assertTrue(
            SecretInputGuard.isSecret(
                isPassword = false,
                viewId = null,
                hintText = "请输入验证码",
                text = null,
                description = null
            )
        )
    }

    @Test
    fun ordinaryFieldIsNotSecret() {
        assertFalse(
            SecretInputGuard.isSecret(
                isPassword = false,
                viewId = "com.example:id/et_nickname",
                hintText = "昵称",
                text = "",
                description = null
            )
        )
    }
}
