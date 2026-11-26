package com.taskwork.phone.model

/**
 * A system-level navigation destination that is independent of any on-screen element.
 * Kept in the phone model layer so both the agent action types and the device layer can use it
 * without creating a package dependency from the phone layer back into the agent.
 */
enum class SystemNavTarget {
    HOME,
    RECENTS,
    NOTIFICATIONS
}