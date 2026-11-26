package com.taskwork.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Local app-lock PIN policy and hashing.
 *
 * Only a salted PBKDF2 digest ever reaches storage; the PIN itself is never persisted, logged
 * or included in a backup. The iteration count is deliberately high enough to make an offline
 * guess on a stolen DataStore file expensive, while still staying under a fraction of a second
 * on the phones this app targets.
 */
object AppLockPin {
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 8
    const val DEFAULT_ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"

    fun isValid(pin: String): Boolean =
        pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }

    fun hash(
        pin: String,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): ByteArray {
        require(isValid(pin)) { "PIN must be 4-8 digits" }
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** Constant-time comparison so a wrong PIN cannot be discovered by timing the check. */
    fun verify(
        pin: String,
        salt: ByteArray,
        expectedHash: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): Boolean {
        if (!isValid(pin) || salt.isEmpty() || expectedHash.isEmpty()) return false
        val actual = hash(pin, salt, iterations)
        return MessageDigest.isEqual(expectedHash, actual)
    }

    fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun decode(value: String): ByteArray? =
        runCatching { Base64.getDecoder().decode(value) }.getOrNull()
}
