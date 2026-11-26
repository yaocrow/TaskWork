package com.taskwork.data.local.entity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleRepeatTest {

    private fun at(hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(2026, 11, 14, hour, minute, 0, 0, ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    @Test
    fun noneDoesNotProduceNextOccurrence() {
        assertEquals(0L, ScheduleRepeat.NONE.nextAfter(at(9)))
    }

    @Test
    fun dailyMovesToTheNextDay() {
        val trigger = at(9, 30)
        val now = at(10, 0)
        val next = ScheduleRepeat.DAILY.nextAfter(trigger, now)
        assertTrue(next > now)
        assertTrue(next >= trigger + 23 * 60 * 60 * 1000L)
    }

    @Test
    fun weeklyMovesToTheNextWeek() {
        val trigger = at(9, 30)
        val now = at(10, 0)
        val next = ScheduleRepeat.WEEKLY.nextAfter(trigger, now)
        assertTrue(next > now)
        assertTrue(next >= trigger + 6 * 24 * 60 * 60 * 1000L)
    }

    @Test
    fun aPastTriggerRollsForwardUntilItIsInTheFuture() {
        val trigger = at(9, 30)
        val later = at(9, 31)
        val next = ScheduleRepeat.DAILY.nextAfter(trigger, later)
        assertTrue(next > later)
    }

    @Test
    fun manualRunBeforeSlotKeepsThePlannedSlot() {
        val trigger = at(18, 0)
        val now = at(10, 0)
        assertEquals(trigger, ScheduleRepeat.DAILY.nextSlotAfterRun(trigger, now))
        assertEquals(trigger, ScheduleRepeat.WEEKLY.nextSlotAfterRun(trigger, now))
    }

    @Test
    fun dueRunAdvancesTheRepeatCalendar() {
        val trigger = at(9, 0)
        val now = at(10, 0)
        val next = ScheduleRepeat.DAILY.nextSlotAfterRun(trigger, now)
        assertTrue(next > now)
        assertTrue(next >= trigger + 23 * 60 * 60 * 1000L)
        assertEquals(0L, ScheduleRepeat.NONE.nextSlotAfterRun(trigger, now))
    }

    @Test
    fun unknownNamesFallBackToSingleRun() {
        assertEquals(ScheduleRepeat.NONE, ScheduleRepeat.fromName(null))
        assertEquals(ScheduleRepeat.NONE, ScheduleRepeat.fromName("broken"))
        assertEquals(ScheduleRepeat.DAILY, ScheduleRepeat.fromName("DAILY"))
    }
}
