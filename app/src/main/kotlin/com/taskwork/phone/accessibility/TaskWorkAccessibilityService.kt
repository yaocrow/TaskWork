package com.taskwork.phone.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * The single accessibility entry point. It only:
 *  - registers its lifecycle with [AccessibilityBridge],
 *  - turns accessibility events into lightweight bookkeeping,
 *  - aborts in-flight waits when the screen turns off or the service is destroyed.
 *
 * All actual reading/actuation is implemented by the capture and actuator packages, which
 * call the platform APIs on this service. The service never enables itself or bypasses
 * system security prompts.
 */
class TaskWorkAccessibilityService : AccessibilityService() {

    private companion object {
        const val TAG = "TaskWorkA11y"
    }

    /** Main-thread scope used by gesture/actuation coroutines. */
    val serviceScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var screenReceiverRegistered = false

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                // Nothing may keep driving the UI while the screen is off.
                AccessibilityBridge.abort()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.onConnected(this)
        runCatching {
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenReceiverRegistered = true
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString()
        AccessibilityBridge.recordEvent(pkg, SystemClock.uptimeMillis())
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            Log.d(TAG, "a11y type=${event.eventType} pkg=$pkg cls=${event.className}")
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> if (affectsStructure(event)) {
                AccessibilityBridge.bumpStructure()
                // Only a window/page transition invalidates observation consistency.
                // Content repaints are handled by bumpStructure and cache invalidation.
                AccessibilityBridge.bumpPage()
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> if (affectsStructure(event)) {
                AccessibilityBridge.bumpStructure()
            }
        }
    }

    /**
     * System UI and emulator chrome keep publishing content/window changes for the clock,
     * the screen-share chip and other overlays while MediaProjection is running. Those are
     * not application structure changes; counting them made every observation look like a
     * perpetually moving page.
     *
     * A window-list notification without an owner is chrome rather than an application
     * page. It must not advance the structure version; app page changes still arrive as
     * TYPE_WINDOW_STATE_CHANGED with a concrete package.
     */
    private fun affectsStructure(event: AccessibilityEvent): Boolean {
        val packageName = event.packageName?.toString() ?: return false
        // The soft keyboard is an overlay window, not the target application page.
        // Its TYPE_WINDOW_STATE_CHANGED arrives when the IME opens/closes; counting it
        // as a page transition makes a task-start observation fail while the user is
        // still typing or just after "手机操控" is tapped. Ignore all IME events.
        if (event.className?.toString() == "android.inputmethodservice.SoftInputWindow") {
            return false
        }
        if (packageName == "com.android.systemui" ||
            packageName == "com.android.permissioncontroller"
        ) {
            return false
        }
        if (packageName.startsWith("com.mumu") || packageName.startsWith("com.netease.mumu")) {
            return false
        }
        if (packageName == "com.taskwork") {
            // The chat UI keeps recomposing while a phone task runs in another app.
            // Those background events are not target-app structure changes; count them
            // only when TaskWork itself is the foreground window.
            val active = runCatching {
                rootInActiveWindow?.packageName?.toString()
            }.getOrNull()
            return active == "com.taskwork"
        }
        return true
    }

    override fun onInterrupt() {
        // The platform asks us to stop feedback; abort any pending operation.
        AccessibilityBridge.abort()
    }

    override fun onDestroy() {
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenReceiverRegistered = false
        }
        serviceScope.cancel()
        AccessibilityBridge.onDisconnected(this)
        super.onDestroy()
    }
}

