package com.taskwork.phone.accessibility

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide bridge between the running [TaskWorkAccessibilityService] and the rest of
 * the app. The service registers itself here; capture/actuation code looks it up instead
 * of holding a long-lived reference that could outlive the service.
 */
object AccessibilityBridge {

    @Volatile
    private var serviceRef: TaskWorkAccessibilityService? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val eventCount = AtomicLong(0)
    private val structureRevision = AtomicLong(0)
    private val pageRevision = AtomicLong(0)
    private val abortGeneration = AtomicLong(0)

    @Volatile
    var lastForegroundPackage: String? = null
        private set

    @Volatile
    var lastEventUptime: Long = 0
        private set

    /**
     * Timestamp of the last event that could change the actionable structure.
     *
     * `lastEventUptime` intentionally includes background/system chrome so it can be used as
     * a general activity signal. Stability waits must use this narrower clock: the soft
     * keyboard, TaskWork's own chat recomposition and the emulator overlay keep emitting
     * events while the target app is already settled.
     */
    @Volatile
    var lastStructureEventAt: Long = 0
        private set

    val service: TaskWorkAccessibilityService? get() = serviceRef

    /**
     * A registered instance with no serviceInfo is a dead registration left behind by a
     * package replace/rebind, not a usable connection. Treating it as connected makes the
     * UI claim "已连接" while every gesture dispatches into the void.
     */
    val isConnected: Boolean get() = serviceRef?.serviceInfo != null

    /**
     * Uptime of the last genuine service teardown. A platform rebind can take about a
     * second; the chat router may use this short grace so a task typed during that window
     * is handed to the executor instead of being rejected as "not connected".
     */
    @Volatile
    var lastDisconnectedAt: Long = 0L
        private set

    fun isRecentlyConnected(graceMs: Long = RECONNECT_GRACE_MS): Boolean {
        val at = lastDisconnectedAt
        return at > 0L && SystemClock.uptimeMillis() - at <= graceMs
    }

    fun onConnected(service: TaskWorkAccessibilityService) {
        serviceRef = service
        _connected.value = service.serviceInfo != null
        Log.d(
            "TaskWorkA11yBridge",
            "connected hash=${System.identityHashCode(service)} " +
                "info=${service.serviceInfo != null} " +
                "capabilities=${service.serviceInfo?.capabilities ?: -1}"
        )
    }

    fun onDisconnected(service: TaskWorkAccessibilityService) {
        // The platform can deliver the old instance's onDestroy after a new instance has
        // already registered. Clearing the bridge unconditionally would leave the UI and
        // the retry preflight reporting "not connected" while the live service is bound.
        // Only the current registration may clear it.
        Log.d(
            "TaskWorkA11yBridge",
            "disconnected hash=${System.identityHashCode(service)} " +
                "current=${serviceRef?.let { System.identityHashCode(it) } ?: -1}"
        )
        if (serviceRef !== service) return
        serviceRef = null
        _connected.value = false
        lastDisconnectedAt = SystemClock.uptimeMillis()
        // Do NOT abort in-flight work here. Android can rebind the service within a second
        // (package replace, UiAutomation hand-off, emulator accessibility restart). Aborting
        // turned that transient teardown into a cancelled task on every ~13 s rebind cycle.
        // Screen-off still calls abort() from the service; a genuinely disabled service is
        // handled by the bounded reconnect wait and the eventual not-connected error.
    }

    /** Long enough for the observed Android rebind, short enough to not mask a real disable. */
    private const val RECONNECT_GRACE_MS = 3_000L

    fun recordEvent(packageName: String?, uptime: Long) {
        eventCount.incrementAndGet()
        lastEventUptime = uptime
        if (packageName != null) lastForegroundPackage = packageName
    }

    /**
     * Resolve the package that owns the active window.
     *
     * [lastForegroundPackage] is updated by every accessibility event, including background
     * apps that keep emitting content changes (maps, chats, download progress). That makes
     * it a poor signal for "which app is in front right now". The active window is the
     * authoritative source and is safe to query from the foreground-pause guard.
     */
    fun activePackage(): String? {
        val service = serviceRef ?: return null
        return runCatching {
            service.windows.firstOrNull { it.isActive }?.root?.packageName?.toString()
                ?: service.rootInActiveWindow?.packageName?.toString()
        }.getOrNull()
    }

    /** Bumped when an event may have changed the actionable structure. */
    fun bumpStructure() {
        lastStructureEventAt = lastEventUptime
        structureRevision.incrementAndGet()
    }

    /**
     * Bumped only when an event may have changed the *page* (window/activity), not when a
     * live surface (map tile, video frame, chat list) repaints its content.
     *
     * Observation consistency must use this revision: a map can emit content changes
     * several times a second forever, but its actionable controls and foreground package
     * remain the same page. [structureRevision] stays for tree/image cache invalidation.
     */
    fun bumpPage() {
        pageRevision.incrementAndGet()
    }

    val structureVersion: Long get() = structureRevision.get()

    val pageVersion: Long get() = pageRevision.get()

    val events: Long get() = eventCount.get()

    /** Invalidates in-flight waits (screen off / service stop). Returns the new generation. */
    fun abort(): Long {
        // A pending approval must not survive an abort: the user comes back to a screen
        // that is no longer the one the request described.
        runCatching { com.taskwork.safety.ApprovalCenter.cancelAll() }
        return abortGeneration.incrementAndGet()
    }

    val currentAbortGeneration: Long get() = abortGeneration.get()
}

