package com.atom.app.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val LOS_ANGELES: ZoneId = ZoneId.of("America/Los_Angeles")
private val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
private val UTC: ZoneId = ZoneId.of("UTC")

class EventsOnTest {
    @Test
    fun `a timed event is bucketed by its local date in the given zone, not UTC`() {
        // 2026-12-25T02:00:00Z is 2026-12-24T18:00:00-08:00 in Los Angeles - still Dec 24 locally.
        val event = CalendarEvent(
            title = "Late call",
            startAt = Instant.parse("2026-12-25T02:00:00Z"),
            endAt = Instant.parse("2026-12-25T03:00:00Z"),
            isAllDay = false,
        )

        assertEquals(listOf(event), eventsOn(listOf(event), LocalDate.of(2026, 12, 24), LOS_ANGELES))
        assertTrue(eventsOn(listOf(event), LocalDate.of(2026, 12, 25), LOS_ANGELES).isEmpty())
    }

    @Test
    fun `an all-day event is bucketed by its UTC date, not shifted a day in a zone west of UTC`() {
        // The classic Android calendar bug: naively converting this Instant through
        // America/Los_Angeles (UTC-8) lands on Dec 24, 4pm - the wrong day for an all-day event.
        val christmas = CalendarEvent(
            title = "Christmas",
            startAt = Instant.parse("2026-12-25T00:00:00Z"),
            endAt = Instant.parse("2026-12-26T00:00:00Z"),
            isAllDay = true,
        )

        assertEquals(listOf(christmas), eventsOn(listOf(christmas), LocalDate.of(2026, 12, 25), LOS_ANGELES))
        assertTrue(eventsOn(listOf(christmas), LocalDate.of(2026, 12, 24), LOS_ANGELES).isEmpty())
    }

    @Test
    fun `an all-day event is correctly placed in a zone east of UTC too`() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val newYear = CalendarEvent(
            title = "New Year's Day",
            startAt = Instant.parse("2027-01-01T00:00:00Z"),
            endAt = Instant.parse("2027-01-02T00:00:00Z"),
            isAllDay = true,
        )

        assertEquals(listOf(newYear), eventsOn(listOf(newYear), LocalDate.of(2027, 1, 1), tokyo))
    }

    @Test
    fun `an event on a different day is excluded`() {
        val event = CalendarEvent(
            title = "Tomorrow",
            startAt = Instant.parse("2026-12-26T10:00:00Z"),
            endAt = Instant.parse("2026-12-26T11:00:00Z"),
            isAllDay = false,
        )

        assertTrue(eventsOn(listOf(event), LocalDate.of(2026, 12, 25), ZoneId.of("UTC")).isEmpty())
    }

    @Test
    fun `nothing scheduled is an empty list, not an error`() {
        assertTrue(eventsOn(emptyList(), LocalDate.of(2026, 12, 25), ZoneId.of("UTC")).isEmpty())
    }

    @Test
    fun `multiple events on the same day come back sorted by start time`() {
        val zone = ZoneId.of("UTC")
        val later = CalendarEvent("Lunch", Instant.parse("2026-12-25T12:00:00Z"), Instant.parse("2026-12-25T13:00:00Z"), false)
        val earlier = CalendarEvent("Breakfast", Instant.parse("2026-12-25T08:00:00Z"), Instant.parse("2026-12-25T09:00:00Z"), false)

        val result = eventsOn(listOf(later, earlier), LocalDate.of(2026, 12, 25), zone)

        assertEquals(listOf(earlier, later), result)
    }

    @Test
    fun `an all-day event sorts by its real position in the day for the given zone, not its raw UTC timestamp`() {
        // The all-day event is stored as UTC midnight Dec 25 (2026-12-25T00:00:00Z). Its real
        // start for someone in Tokyo (UTC+9) is Dec 25 local midnight = 2026-12-24T15:00:00Z -
        // *before* breakfast at 8am Tokyo local (2026-12-24T23:00:00Z). A raw-instant sort would
        // compare the all-day event's stored 00:00-Dec25-UTC directly against breakfast's
        // 23:00-Dec24-UTC and wrongly put breakfast first.
        val breakfast = CalendarEvent("Breakfast", Instant.parse("2026-12-24T23:00:00Z"), Instant.parse("2026-12-24T23:30:00Z"), false)
        val allDay = CalendarEvent("Holiday", Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"), true)

        val result = eventsOn(listOf(breakfast, allDay), LocalDate.of(2026, 12, 25), TOKYO)

        assertEquals(listOf(allDay, breakfast), result)
    }

    @Test
    fun `an event spanning midnight overlaps both days`() {
        val zone = ZoneId.of("UTC")
        val overnight = CalendarEvent(
            title = "Overnight flight",
            startAt = Instant.parse("2026-12-25T22:00:00Z"),
            endAt = Instant.parse("2026-12-26T04:00:00Z"),
            isAllDay = false,
        )

        assertEquals(listOf(overnight), eventsOn(listOf(overnight), LocalDate.of(2026, 12, 25), zone))
        assertEquals(listOf(overnight), eventsOn(listOf(overnight), LocalDate.of(2026, 12, 26), zone))
    }
}

class NextEventTest {
    @Test
    fun `picks the earliest of several future events`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val soon = CalendarEvent("Soon", now.plusSeconds(60), now.plusSeconds(120), false)
        val later = CalendarEvent("Later", now.plusSeconds(3600), now.plusSeconds(7200), false)

        assertEquals(soon, nextEvent(listOf(later, soon), now, UTC))
    }

    @Test
    fun `an already-started event is not next`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val past = CalendarEvent("Past", now.minusSeconds(3600), now.minusSeconds(1800), false)
        val future = CalendarEvent("Future", now.plusSeconds(60), now.plusSeconds(120), false)

        assertEquals(future, nextEvent(listOf(past, future), now, UTC))
    }

    @Test
    fun `an event starting exactly now still counts as next`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val event = CalendarEvent("Right now", now, now.plusSeconds(60), false)

        assertEquals(event, nextEvent(listOf(event), now, UTC))
    }

    @Test
    fun `Los Angeles 6pm Dec 25 - a Dec 26 all-day event is not already-started`() {
        // now = 2026-12-25T18:00:00-08:00 = 2026-12-26T02:00:00Z
        val now = Instant.parse("2026-12-26T02:00:00Z")
        val allDayTomorrow = CalendarEvent("Boxing Day", Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-27T00:00:00Z"), true)

        assertEquals(allDayTomorrow, nextEvent(listOf(allDayTomorrow), now, LOS_ANGELES))
    }

    @Test
    fun `Los Angeles 1pm Dec 25 - a Dec 26 all-day event doesn't outrank a 5pm event today`() {
        // now = 2026-12-25T13:00:00-08:00 = 2026-12-25T21:00:00Z
        val now = Instant.parse("2026-12-25T21:00:00Z")
        val allDayTomorrow = CalendarEvent("Boxing Day", Instant.parse("2026-12-26T00:00:00Z"), Instant.parse("2026-12-27T00:00:00Z"), true)
        // 5pm Dec 25 Los Angeles local = 2026-12-26T01:00:00Z
        val fivePmToday = CalendarEvent("Dinner", Instant.parse("2026-12-26T01:00:00Z"), Instant.parse("2026-12-26T02:00:00Z"), false)

        assertEquals(fivePmToday, nextEvent(listOf(allDayTomorrow, fivePmToday), now, LOS_ANGELES))
    }

    @Test
    fun `Tokyo 8am Dec 25 - today's all-day event has already started, so it isn't next`() {
        // now = 2026-12-25T08:00:00+09:00 = 2026-12-24T23:00:00Z
        val now = Instant.parse("2026-12-24T23:00:00Z")
        val christmas = CalendarEvent("Christmas", Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-26T00:00:00Z"), true)

        assertNull(nextEvent(listOf(christmas), now, TOKYO))
    }

    @Test
    fun `no upcoming events is null, not an error`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val past = CalendarEvent("Past", now.minusSeconds(3600), now.minusSeconds(1800), false)

        assertNull(nextEvent(listOf(past), now, UTC))
        assertNull(nextEvent(emptyList(), now, UTC))
    }
}

class UpcomingEventsTest {
    @Test
    fun `returns up to limit events, soonest first`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val first = CalendarEvent("First", now.plusSeconds(60), now.plusSeconds(120), false)
        val second = CalendarEvent("Second", now.plusSeconds(3600), now.plusSeconds(7200), false)
        val third = CalendarEvent("Third", now.plusSeconds(7200), now.plusSeconds(10800), false)

        val result = upcomingEvents(listOf(third, first, second), now, UTC, limit = 2)

        assertEquals(listOf(first, second), result)
    }

    @Test
    fun `fewer events than limit just returns what there is`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val only = CalendarEvent("Only", now.plusSeconds(60), now.plusSeconds(120), false)

        assertEquals(listOf(only), upcomingEvents(listOf(only), now, UTC, limit = 3))
    }

    @Test
    fun `no upcoming events is an empty list, not an error`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val past = CalendarEvent("Past", now.minusSeconds(3600), now.minusSeconds(1800), false)

        assertTrue(upcomingEvents(listOf(past), now, UTC, limit = 3).isEmpty())
        assertTrue(upcomingEvents(emptyList(), now, UTC, limit = 3).isEmpty())
    }

    @Test
    fun `excludes already-started events, same as nextEvent`() {
        val now = Instant.parse("2026-12-25T00:00:00Z")
        val past = CalendarEvent("Past", now.minusSeconds(3600), now.minusSeconds(1800), false)
        val future = CalendarEvent("Future", now.plusSeconds(60), now.plusSeconds(120), false)

        assertEquals(listOf(future), upcomingEvents(listOf(past, future), now, UTC, limit = 3))
    }
}
