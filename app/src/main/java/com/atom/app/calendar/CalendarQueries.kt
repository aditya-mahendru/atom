package com.atom.app.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The moment [event] actually begins, in real, comparable terms - for a timed event that's just
 * [CalendarEvent.startAt], but for an all-day event, [CalendarEvent.startAt] is a UTC-floating
 * date, not a real instant (see [CalendarEvent]). Re-anchoring that date to midnight in [zone]
 * gives the instant the event genuinely starts *for someone in that zone*, which is what ordering
 * and "has this started yet" comparisons against a real `Instant` actually need.
 */
fun effectiveStartAt(event: CalendarEvent, zone: ZoneId): Instant =
    if (event.isAllDay) {
        event.startAt.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant()
    } else {
        event.startAt
    }

/**
 * Every event from [events] that overlaps [date] - a timed event's range is interpreted in
 * [zone], but an all-day event's is interpreted in UTC regardless of [zone] (see [CalendarEvent]):
 * using [zone] for an all-day event would shift it a calendar day in any zone west of UTC, since
 * Android stores its begin/end as UTC-floating timestamps, not a real moment in time.
 */
fun eventsOn(events: List<CalendarEvent>, date: LocalDate, zone: ZoneId): List<CalendarEvent> {
    val localDayStart = date.atStartOfDay(zone).toInstant()
    val localDayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
    val utcDayStart = date.atStartOfDay(ZoneOffset.UTC).toInstant()
    val utcDayEnd = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()

    return events
        .filter { event ->
            if (event.isAllDay) {
                event.startAt < utcDayEnd && event.endAt > utcDayStart
            } else {
                event.startAt < localDayEnd && event.endAt > localDayStart
            }
        }
        // effectiveStartAt, not the raw stored startAt: an all-day event's UTC-midnight timestamp
        // sorts inconsistently against same-day timed events depending on the zone's UTC offset -
        // its real position in the day, for someone in `zone`, is what listening order should follow.
        .sortedBy { effectiveStartAt(it, zone) }
}

/**
 * Up to [limit] events from [events] with the earliest real start at or after [from] - already-
 * started events don't count as upcoming. [zone] matters here for exactly the reason it matters
 * in [eventsOn]: comparing an all-day event's raw UTC-floating `startAt` directly against [from]
 * (or against another event's real `startAt`) is wrong in either direction - it can mark an
 * all-day event for *tomorrow* (local) as already past, rank it ahead of a *today* event that's
 * actually sooner, or call an all-day event that's already under way (local) as still upcoming -
 * all three confirmed live against concrete zones in review, not hypothetical.
 */
fun upcomingEvents(events: List<CalendarEvent>, from: Instant, zone: ZoneId, limit: Int): List<CalendarEvent> =
    events
        .map { it to effectiveStartAt(it, zone) }
        .filter { (_, startAt) -> startAt >= from }
        .sortedBy { (_, startAt) -> startAt }
        .take(limit)
        .map { (event, _) -> event }

/** The single soonest upcoming event, or null if there isn't one - see [upcomingEvents]. */
fun nextEvent(events: List<CalendarEvent>, from: Instant, zone: ZoneId): CalendarEvent? =
    upcomingEvents(events, from, zone, limit = 1).firstOrNull()
