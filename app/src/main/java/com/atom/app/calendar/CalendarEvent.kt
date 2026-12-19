package com.atom.app.calendar

import java.time.Instant

/**
 * One event instance (a recurring event's individual occurrence already expanded - see
 * [AndroidCalendarReader]'s use of `CalendarContract.Instances`, not `Events`).
 *
 * [isAllDay] events need their own handling wherever [startAt]/[endAt] are turned into a date a
 * person would recognize: Android stores their begin/end as UTC-floating timestamps representing
 * a calendar date, not a real instant - converting them through the device's local time zone (the
 * way a normal, timed event's instant is converted) can shift the date by one in zones west of
 * UTC. See `CalendarQueries.kt`'s `eventsOn`/`nextEvent` for where that's actually handled.
 */
data class CalendarEvent(
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val isAllDay: Boolean,
)
