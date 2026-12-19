package com.atom.app.calendar

/**
 * The read-only boundary onto the phone's own calendar. Deliberately returns every event
 * instance overlapping a raw UTC millisecond range, not "today's events" or "the next event" -
 * those decisions need to tell a timed event (interpreted in the caller's time zone) apart from
 * an all-day one (interpreted in UTC, regardless of zone - see [CalendarEvent]), which is exactly
 * the kind of logic worth keeping in plain, testable functions (`CalendarQueries.kt`) rather than
 * inside the one implementation that can't be unit-tested without a real device
 * ([AndroidCalendarReader], which queries `CalendarContract.Instances` via `ContentResolver`).
 */
interface CalendarReader {
    suspend fun eventsBetween(startAtEpochMillis: Long, endAtEpochMillis: Long): List<CalendarEvent>
}
