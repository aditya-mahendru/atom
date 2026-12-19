package com.atom.app.calendar

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema
import java.time.Clock
import java.time.Duration

private val LOOKAHEAD = Duration.ofDays(60)

class NextEventTool(
    private val reader: CalendarReader,
    private val clock: Clock = Clock.systemDefaultZone(),
) : Tool {
    override val name = "next_event"
    override val description = "The next upcoming calendar event, read-only."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val now = clock.instant()
        // Starts a day early, same reasoning as EventsTodayTool: an all-day event relevant to
        // "now" in the caller's zone can be stored (UTC-floating) just before `now` in raw terms.
        val events = reader.eventsBetween(now.minus(Duration.ofDays(1)).toEpochMilli(), now.plus(LOOKAHEAD).toEpochMilli())
        return ToolOutcome.Success(describeNextEvent(nextEvent(events, now, clock.zone), clock.zone))
    }
}
