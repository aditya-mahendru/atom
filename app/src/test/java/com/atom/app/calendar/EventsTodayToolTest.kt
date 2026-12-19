package com.atom.app.calendar

import com.atom.app.agent.ToolOutcome
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EventsTodayToolTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-25T18:00:00Z"), ZoneId.of("UTC"))

    @Test
    fun `reports nothing scheduled`() = runTest {
        val tool = EventsTodayTool(FakeCalendarReader(emptyList()), clock)

        val outcome = tool.call("{}") as ToolOutcome.Success

        assertEquals("Nothing is on your calendar today.", outcome.result)
    }

    @Test
    fun `reports today's events, filtering out events from other days`() = runTest {
        val today = CalendarEvent("Standup", Instant.parse("2026-12-25T09:00:00Z"), Instant.parse("2026-12-25T09:15:00Z"), false)
        val tomorrow = CalendarEvent("Later", Instant.parse("2026-12-26T09:00:00Z"), Instant.parse("2026-12-26T09:15:00Z"), false)
        val tool = EventsTodayTool(FakeCalendarReader(listOf(today, tomorrow)), clock)

        val outcome = tool.call("{}") as ToolOutcome.Success

        assertEquals("You have one event today: Standup, at 9:00 AM.", outcome.result)
    }

    @Test
    fun `widens the fetch range by a day on each side, for all-day events near the boundary`() = runTest {
        val reader = FakeCalendarReader(emptyList())
        val tool = EventsTodayTool(reader, clock)

        tool.call("{}")

        val (from, to) = reader.requestedRanges.single()
        assertEquals(Instant.parse("2026-12-24T00:00:00Z").toEpochMilli(), from)
        assertEquals(Instant.parse("2026-12-27T00:00:00Z").toEpochMilli(), to)
    }
}
