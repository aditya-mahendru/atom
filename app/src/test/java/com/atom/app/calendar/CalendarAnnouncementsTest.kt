package com.atom.app.calendar

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

private val UTC: ZoneId = ZoneId.of("UTC")

class CalendarAnnouncementsTest {
    @Test
    fun `no events today says so plainly`() {
        assertEquals("Nothing is on your calendar today.", describeEventsToday(emptyList(), UTC))
    }

    @Test
    fun `one event today`() {
        val event = CalendarEvent("Dentist", Instant.parse("2026-12-25T15:00:00Z"), Instant.parse("2026-12-25T16:00:00Z"), false)

        assertEquals("You have one event today: Dentist, at 3:00 PM.", describeEventsToday(listOf(event), UTC))
    }

    @Test
    fun `multiple events today are all listed`() {
        val first = CalendarEvent("Standup", Instant.parse("2026-12-25T09:00:00Z"), Instant.parse("2026-12-25T09:15:00Z"), false)
        val second = CalendarEvent("Lunch", Instant.parse("2026-12-25T12:00:00Z"), Instant.parse("2026-12-25T13:00:00Z"), false)

        assertEquals(
            "You have 2 events today: Standup, at 9:00 AM, Lunch, at 12:00 PM.",
            describeEventsToday(listOf(first, second), UTC),
        )
    }

    @Test
    fun `an all-day event today says so without a time`() {
        val event = CalendarEvent("Holiday", Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"), true)

        assertEquals("You have one event today: Holiday, all day.", describeEventsToday(listOf(event), UTC))
    }

    @Test
    fun `no upcoming events says so plainly`() {
        assertEquals("You have no upcoming events.", describeNextEvent(null, UTC))
    }

    @Test
    fun `the next event includes both the time and the date`() {
        val event = CalendarEvent("Flight", Instant.parse("2026-12-25T15:00:00Z"), Instant.parse("2026-12-25T18:00:00Z"), false)

        assertEquals(
            "Your next event is Flight, at 3:00 PM on Friday, December 25.",
            describeNextEvent(event, UTC),
        )
    }

    @Test
    fun `the next event, if all-day, has no time but still has a date`() {
        val event = CalendarEvent("Holiday", Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"), true)

        assertEquals(
            "Your next event is Holiday, all day on Friday, December 25.",
            describeNextEvent(event, UTC),
        )
    }
}
