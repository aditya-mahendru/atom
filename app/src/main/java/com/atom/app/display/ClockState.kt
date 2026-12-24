package com.atom.app.display

import com.atom.app.calendar.CalendarEvent
import com.atom.app.calendar.effectiveStartAt
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.US)

private const val MAX_EVENTS_SHOWN = 3

data class DisplayEvent(val time: String, val name: String, val countdown: String?)

data class ClockState(val time: String, val date: String, val events: List<DisplayEvent>)

/**
 * Everything the clock scene shows, built from raw inputs - pure, so it's unit-tested without
 * rendering anything. [candidates] is the caller's own [com.atom.app.calendar.upcomingEvents]
 * result (already filtered to what's upcoming from [now], soonest first) - but NOT yet limited to
 * today, since a bare `HH:mm`/"All day" row has no date and would otherwise be misread as later
 * today when it's actually tomorrow or beyond. This is what makes "Nothing else today" true to its
 * name: only events before local midnight are shown, then capped to the first three. Only the
 * first shown event gets a countdown, matching `design/atom-display-prototype.html`'s own behavior.
 */
fun clockStateAt(now: Instant, zone: ZoneId, candidates: List<CalendarEvent>): ClockState {
    val zoned = now.atZone(zone)
    val endOfToday = zoned.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
    val events = candidates
        .filter { effectiveStartAt(it, zone) < endOfToday }
        .take(MAX_EVENTS_SHOWN)
        .mapIndexed { index, event ->
            DisplayEvent(
                time = if (event.isAllDay) "All day" else TIME_FORMAT.format(event.startAt.atZone(zone)),
                name = event.title,
                countdown = if (index == 0) countdownText(Duration.between(now, effectiveStartAt(event, zone))) else null,
            )
        }
    return ClockState(
        time = TIME_FORMAT.format(zoned),
        date = DATE_FORMAT.format(zoned),
        events = events,
    )
}

/**
 * The corner readout's dim subtitle while Atom is talking - matches
 * design/atom-display-prototype.html's tick(): the next event's name and time, or nothing if
 * there isn't one.
 */
fun miniClockSubtitle(nextEvent: DisplayEvent?): String? =
    nextEvent?.let { "${it.name} at ${it.time}" }
