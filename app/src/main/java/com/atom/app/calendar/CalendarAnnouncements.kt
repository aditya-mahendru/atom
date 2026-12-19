package com.atom.app.calendar

import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)

/** What [events] looks like spoken aloud - always a complete sentence, including when there's
 * nothing scheduled (never an empty string). */
fun describeEventsToday(events: List<CalendarEvent>, zone: ZoneId): String {
    if (events.isEmpty()) return "Nothing is on your calendar today."
    val countWord = if (events.size == 1) "one event" else "${events.size} events"
    val parts = events.joinToString(", ") { describeOneEvent(it, zone, includeDate = false) }
    return "You have $countWord today: $parts."
}

/** What the next upcoming event looks like spoken aloud, or the no-events case - [event] is
 * typically the result of [nextEvent]. */
fun describeNextEvent(event: CalendarEvent?, zone: ZoneId): String {
    if (event == null) return "You have no upcoming events."
    return "Your next event is ${describeOneEvent(event, zone, includeDate = true)}."
}

private fun describeOneEvent(event: CalendarEvent, zone: ZoneId, includeDate: Boolean): String {
    // An all-day event's stored instant is UTC-floating (see CalendarEvent) - displaying it in
    // the device's zone instead of UTC could print the wrong calendar date.
    val displayZone = if (event.isAllDay) ZoneOffset.UTC else zone
    val zoned = event.startAt.atZone(displayZone)
    val time = if (event.isAllDay) "all day" else "at ${TIME_FORMAT.format(zoned)}"
    return if (includeDate) "${event.title}, $time on ${DATE_FORMAT.format(zoned)}" else "${event.title}, $time"
}
