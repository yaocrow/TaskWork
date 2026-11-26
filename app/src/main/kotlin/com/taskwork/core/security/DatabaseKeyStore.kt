package com.taskwork.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom
import java.util.Base64

/**
 * Owns the random SQLCipher passphrase for the local Room database.
 *
 * The passphrase is generated once on-device and stored as a value inside
 * [EncryptedSharedPreferences], whose master key is a non-exportable Android Keystore AES-256
 * key. Nothing in a plain preferences file, the database header or a log contains the key.
 *
 * The value is ASCII (43 URL-safe Base64 characters), not raw random bytes, so it can be
 * supplied both as UTF-8 bytes to [net.zetetic.database.sqlcipher.SupportOpenHelperFactory]
 * and verbatim to `ATTACH DATABASE ... KEY ?` during one-time migration. Blob keys would
 * require `x'...'` syntax in the latter path and are easy to mismatch.
 */
class DatabaseKeyStore(private val context: Context) {

    private val preferences: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        @Suppress("DEPRECATION")
        EncryptedSharedPreferences.create(
            context.applicationContext,
            SECURE_PREFERENCES_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /** Returns the existing passphrase, creating it atomically on first launch. */
    @Synchronized
    fun getOrCreatePassphrase(): String {
        preferences.getString(KEY_DATABASE_PASSPHRASE, null)
            ?.takeIf { it.length >= MIN_PASSPHRASE_LENGTH }
            ?.let { return it }

        val random = ByteArray(PASSPHRASE_BYTES)
        SecureRandom().nextBytes(random)
        val passphrase = Base64.getUrlEncoder().withoutPadding().encodeToString(random)
        check(preferences.edit().putString(KEY_DATABASE_PASSPHRASE, passphrase).commit()) {
            "Unable to persist the database passphrase"
        }
        return passphrase
    }

    private companion object {
        const val SECURE_PREFERENCES_NAME = "taskwork_secure_store"
        const val KEY_DATABASE_PASSPHRASE = "database_passphrase_v1"
        const val PASSPHRASE_BYTES = 32
        const val MIN_PASSPHRASE_LENGTH = 32
    }
}
