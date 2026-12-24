package com.atom.app.display

import com.atom.app.calendar.CalendarEvent
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val UTC: ZoneId = ZoneId.of("UTC")

class ClockStateTest {
    @Test
    fun `formats the time and date`() {
        val now = Instant.parse("2026-12-25T09:30:00Z")

        val state = clockStateAt(now, UTC, emptyList())

        assertEquals("09:30", state.time)
        assertEquals("Friday, 25 December", state.date)
    }

    @Test
    fun `no upcoming events is an empty list, not an error`() {
        val now = Instant.parse("2026-12-25T09:30:00Z")

        assertTrue(clockStateAt(now, UTC, emptyList()).events.isEmpty())
    }

    @Test
    fun `only the first event gets a countdown`() {
        val now = Instant.parse("2026-12-25T09:00:00Z")
        val first = CalendarEvent("Standup", Instant.parse("2026-12-25T09:15:00Z"), Instant.parse("2026-12-25T09:30:00Z"), false)
        val second = CalendarEvent("Lunch", Instant.parse("2026-12-25T12:00:00Z"), Instant.parse("2026-12-25T13:00:00Z"), false)

        val state = clockStateAt(now, UTC, listOf(first, second))

        assertEquals("in 15 min", state.events[0].countdown)
        assertNull(state.events[1].countdown)
    }

    @Test
    fun `an event's time and name are shown`() {
        val now = Instant.parse("2026-12-25T09:00:00Z")
        val event = CalendarEvent("Standup", Instant.parse("2026-12-25T09:15:00Z"), Instant.parse("2026-12-25T09:30:00Z"), false)

        val state = clockStateAt(now, UTC, listOf(event))

        assertEquals("09:15", state.events[0].time)
        assertEquals("Standup", state.events[0].name)
    }

    @Test
    fun `an all-day event shows All day instead of a specific time`() {
        val now = Instant.parse("2026-12-25T09:00:00Z")
        val holiday = CalendarEvent("Holiday", Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"), true)

        val state = clockStateAt(now, UTC, listOf(holiday))

        assertEquals("All day", state.events[0].time)
    }

    @Test
    fun `a future-day all-day event is excluded even when its raw UTC date matches today's UTC date`() {
        val losAngeles = ZoneId.of("America/Los_Angeles")
        // now = 8pm Dec 25 LA local = 4am Dec 26 UTC, so today in LA is still the 25th. A raw-UTC
        // date comparison would see this Dec-26-UTC-midnight event as matching "today's" UTC date
        // and wrongly include it; zone-anchored, it's tomorrow in LA and must be excluded.
        val now = Instant.parse("2026-12-26T04:00:00Z")
        val boxingDay = CalendarEvent("Boxing Day", Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-27T00:00:00Z"), true)

        val state = clockStateAt(now, losAngeles, listOf(boxingDay))

        assertTrue(state.events.isEmpty())
    }

    @Test
    fun `an event tomorrow is not shown as if it were later today`() {
        val now = Instant.parse("2026-12-25T23:00:00Z")
        val tomorrow = CalendarEvent("Standup", Instant.parse("2026-12-26T09:00:00Z"), Instant.parse("2026-12-26T09:30:00Z"), false)

        val state = clockStateAt(now, UTC, listOf(tomorrow))

        assertTrue(state.events.isEmpty())
    }

    @Test
    fun `an event later today is shown even with events tomorrow in the candidate list`() {
        val now = Instant.parse("2026-12-25T09:00:00Z")
        val today = CalendarEvent("Standup", Instant.parse("2026-12-25T09:15:00Z"), Instant.parse("2026-12-25T09:30:00Z"), false)
        val tomorrow = CalendarEvent("Dentist", Instant.parse("2026-12-26T10:00:00Z"), Instant.parse("2026-12-26T10:30:00Z"), false)

        val state = clockStateAt(now, UTC, listOf(today, tomorrow))

        assertEquals(1, state.events.size)
        assertEquals("Standup", state.events[0].name)
    }

    @Test
    fun `an event exactly at midnight belongs to tomorrow, not today`() {
        val now = Instant.parse("2026-12-25T23:00:00Z")
        val midnight = CalendarEvent("New year", Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-26T00:30:00Z"), false)

        val state = clockStateAt(now, UTC, listOf(midnight))

        assertTrue(state.events.isEmpty())
    }

    @Test
    fun `only the first three of today's events are shown`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val events = (1..4).map {
            CalendarEvent("Event $it", Instant.parse("2026-12-25T0${it}:00:00Z"), Instant.parse("2026-12-25T0${it}:30:00Z"), false)
        }

        val state = clockStateAt(now, UTC, events)

        assertEquals(3, state.events.size)
        assertEquals("Event 1", state.events[0].name)
        assertEquals("Event 3", state.events[2].name)
    }

    @Test
    fun `mini-clock subtitle names the next event and when it is`() {
        val event = DisplayEvent(time = "09:15", name = "Standup", countdown = "in 15 min")

        assertEquals("Standup at 09:15", miniClockSubtitle(event))
    }

    @Test
    fun `mini-clock subtitle is absent when there is no next event`() {
        assertNull(miniClockSubtitle(null))
    }
}
