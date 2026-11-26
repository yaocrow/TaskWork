package com.taskwork.core.security

/**
 * SQLCipher is a native library; the AAR does not load it automatically.
 * This must run before the migration opens a connection *and* before Room opens its
 * SupportSQLiteOpenHelper, otherwise the first database call fails with UnsatisfiedLinkError.
 */
object SqlCipherNative {
    private var loaded = false

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        System.loadLibrary("sqlcipher")
        loaded = true
    }
}
