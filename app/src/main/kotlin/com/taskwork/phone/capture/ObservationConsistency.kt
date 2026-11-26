package com.taskwork.phone.capture

/** Validates that a fused observation still describes the same device screen after suspension. */
internal object ObservationConsistency {
    fun isCurrent(
        expectedVersion: Long,
        currentVersion: Long,
        expectedPackage: String?,
        currentPackage: String?
    ): Boolean {
        if (expectedVersion != currentVersion) return false
        if (expectedPackage.isNullOrBlank() || currentPackage.isNullOrBlank()) return true
        return expectedPackage == currentPackage
    }

    /**
     * Page-level consistency for live surfaces (maps, video, chat lists).
     *
     * A content revision is allowed to move while the same window/page is merely
     * repainting; a page transition or a foreground package change is not. Tree and
     * image caches still use [AccessibilityBridge.structureVersion], so accepting
     * content churn here does not reuse a stale tree.
     */
    fun isPageCurrent(
        expectedPageVersion: Long,
        currentPageVersion: Long,
        expectedPackage: String?,
        currentPackage: String?
    ): Boolean {
        if (expectedPageVersion != currentPageVersion) return false
        if (expectedPackage.isNullOrBlank() || currentPackage.isNullOrBlank()) return true
        return expectedPackage == currentPackage
    }
}
