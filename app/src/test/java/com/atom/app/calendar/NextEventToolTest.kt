package com.atom.app.calendar

import com.atom.app.agent.ToolOutcome
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class NextEventToolTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-25T18:00:00Z"), ZoneId.of("UTC"))

    @Test
    fun `reports no upcoming events`() = runTest {
        val tool = NextEventTool(FakeCalendarReader(emptyList()), clock)

        val outcome = tool.call("{}") as ToolOutcome.Success

        assertEquals("You have no upcoming events.", outcome.result)
    }

    @Test
    fun `reports the soonest upcoming event, skipping ones already in the past`() = runTest {
        val past = CalendarEvent("Past", Instant.parse("2026-12-25T10:00:00Z"), Instant.parse("2026-12-25T11:00:00Z"), false)
        val soon = CalendarEvent("Dinner", Instant.parse("2026-12-25T19:00:00Z"), Instant.parse("2026-12-25T20:00:00Z"), false)
        val later = CalendarEvent("Next week", Instant.parse("2027-01-01T19:00:00Z"), Instant.parse("2027-01-01T20:00:00Z"), false)
        val tool = NextEventTool(FakeCalendarReader(listOf(past, later, soon)), clock)

        val outcome = tool.call("{}") as ToolOutcome.Success

        assertEquals("Your next event is Dinner, at 7:00 PM on Friday, December 25.", outcome.result)
    }
}
