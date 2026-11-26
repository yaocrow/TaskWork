package com.taskwork.phone.accessibility

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Reads whether TaskWork's accessibility service is enabled and connected.
 *
 * This helper only inspects the system-secure setting and the in-process bridge; it never
 * attempts to enable the permission itself. Use [settingsIntent] to guide the user to the
 * system accessibility screen.
 */
object AccessibilityStatus {

    /** Flat component name of the service. */
    private const val SERVICE_FLAT =
        "com.taskwork/com.taskwork.phone.accessibility.TaskWorkAccessibilityService"

    fun isServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(SERVICE_FLAT, ignoreCase = true) }
    }

    /** Whether the service is currently running and registered with the bridge. */
    fun isConnected(): Boolean = AccessibilityBridge.isConnected

    /**
     * Routing gate for a newly typed phone task. A live service is authoritative; a service
     * torn down within the last few seconds is likely mid-rebind and must not make the chat
     * reject the task with "not connected". The executor itself waits for the new instance.
     */
    fun isReadyForTask(context: Context): Boolean =
        AccessibilityBridge.isConnected ||
            AccessibilityBridge.isRecentlyConnected() ||
            isServiceEnabled(context)

    /**
     * A live bridge registration is the authoritative readiness signal. The secure
     * setting can lag behind an adb/app rebind, and showing "未连接" while gestures
     * actually dispatch makes users re-grant a permission that is already working.
     */
    fun isReady(context: Context): Boolean = isConnected()

    /** System settings screen intent; the user grants the permission themselves. */
    fun settingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
}
