package com.atom.app.calendar

/** Returns a fixed list of events regardless of the requested range - the range-narrowing logic
 * itself lives in [AndroidCalendarReader] (untestable in a plain JVM test) and isn't what these
 * tool/query tests are checking. */
class FakeCalendarReader(private val events: List<CalendarEvent>) : CalendarReader {
    val requestedRanges = mutableListOf<Pair<Long, Long>>()

    override suspend fun eventsBetween(startAtEpochMillis: Long, endAtEpochMillis: Long): List<CalendarEvent> {
        requestedRanges.add(startAtEpochMillis to endAtEpochMillis)
        return events
    }
}
