package com.taskwork.data.chat

import java.io.File

/** Pure path rules for private chat images, kept Android-free so they can be unit-tested. */
internal object ChatImagePathPolicy {

    /**
     * True only for an existing regular file directly inside [root]. Canonical paths stop
     * database rows such as ../../other-file from escaping the app-private image directory.
     */
    fun isManagedFile(root: File, candidate: File): Boolean {
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return false
        val canonicalCandidate = runCatching { candidate.canonicalFile }.getOrNull() ?: return false
        return canonicalCandidate.parentFile == canonicalRoot && canonicalCandidate.isFile
    }

    fun isManagedPath(root: File, path: String): Boolean {
        if (path.isBlank()) return false
        return isManagedFile(root, File(path))
    }
}
