package com.taskwork.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPinTest {

    private val salt = ByteArray(16) { (it + 1).toByte() }

    @Test
    fun acceptsOnlyFourToEightDigits() {
        assertTrue(AppLockPin.isValid("1234"))
        assertTrue(AppLockPin.isValid("12345678"))
        assertFalse(AppLockPin.isValid("123"))
        assertFalse(AppLockPin.isValid("123456789"))
        assertFalse(AppLockPin.isValid("12a4"))
        assertFalse(AppLockPin.isValid("１２３４"))
    }

    @Test
    fun hashIsDeterministicForSamePinAndSalt() {
        val first = AppLockPin.hash("2468", salt, iterations = 1_000)
        val second = AppLockPin.hash("2468", salt, iterations = 1_000)
        assertArrayEquals(first, second)
    }

    @Test
    fun differentPinsProduceDifferentHashes() {
        val first = AppLockPin.hash("2468", salt, iterations = 1_000)
        val second = AppLockPin.hash("1357", salt, iterations = 1_000)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun verifyAcceptsOnlyTheMatchingPin() {
        val hash = AppLockPin.hash("2468", salt, iterations = 1_000)
        assertTrue(AppLockPin.verify("2468", salt, hash, iterations = 1_000))
        assertFalse(AppLockPin.verify("2469", salt, hash, iterations = 1_000))
        assertFalse(AppLockPin.verify("abc", salt, hash, iterations = 1_000))
    }

    @Test
    fun encodedHashRoundTrips() {
        val hash = AppLockPin.hash("135790", salt, iterations = 1_000)
        val decoded = AppLockPin.decode(AppLockPin.encode(hash))
        assertNotNull(decoded)
        assertArrayEquals(hash, decoded)
        assertFalse(AppLockPin.verify("135790", salt, ByteArray(0), iterations = 1_000))
    }
}
