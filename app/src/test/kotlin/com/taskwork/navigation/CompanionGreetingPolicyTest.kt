package com.taskwork.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionGreetingPolicyTest {

    @Test
    fun homeNeverAutoGreets() {
        assertFalse(companionAutoGreetingEnabled(Routes.HOME))
    }

    @Test
    fun otherTopLevelScreensKeepProactiveGreeting() {
        listOf(
            Routes.CHAT,
            Routes.SETTINGS,
            Routes.USAGE_STATS,
            Routes.BACKUP,
            Routes.ARTIFACTS,
            Routes.MEMORY,
            Routes.SCHEDULED_TASKS
        ).forEach { route ->
            assertTrue(route, companionAutoGreetingEnabled(route))
        }
    }

    @Test
    fun nestedRouteFallsBackToGreeting() {
        assertTrue(companionAutoGreetingEnabled("task_record_detail/7"))
    }

    @Test
    fun onlyHomeDocksTheBubble() {
        assertTrue(companionBubbleDocked(Routes.HOME))
        assertFalse(companionBubbleDocked(Routes.USAGE_STATS))
        assertFalse(companionBubbleDocked(null))
    }
}