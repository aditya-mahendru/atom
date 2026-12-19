package com.atom.app.calendar

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema
import java.time.Clock
import java.time.LocalDate

class EventsTodayTool(
    private val reader: CalendarReader,
    private val clock: Clock = Clock.systemDefaultZone(),
) : Tool {
    override val name = "events_today"
    override val description = "Lists today's calendar events, read-only, in chronological order."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val zone = clock.zone
        val today = LocalDate.now(clock)
        // Widened by a day on each side: an all-day event is interpreted in UTC (see
        // CalendarQueries.eventsOn), so it can be stored just outside today's zone-local
        // fetch range and still belong to it.
        val from = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val events = eventsOn(reader.eventsBetween(from, to), today, zone)
        return ToolOutcome.Success(describeEventsToday(events, zone))
    }
}
