package com.atom.app.calendar

import android.content.Context
import android.provider.CalendarContract
import android.util.Log
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "AtomCalendar"

/**
 * Queries `CalendarContract.Instances` - not the raw `Events` table, which leaves recurring
 * events as unexpanded recurrence rules - via a plain `ContentResolver` query, so recurring events
 * already come back as concrete, individual occurrences. Android-framework dependent, so this
 * isn't unit-testable in a plain JVM test (see CLAUDE.md's coverage-exclusion list); the day-
 * bucketing and all-day/time-zone logic that actually needs testing lives in `CalendarQueries.kt`
 * instead, operating on the plain [CalendarEvent] this returns.
 */
class AndroidCalendarReader(private val context: Context) : CalendarReader {
    override suspend fun eventsBetween(startAtEpochMillis: Long, endAtEpochMillis: Long): List<CalendarEvent> =
        // The query below blocks on disk/IPC and never switches threads on its own - without this,
        // every caller (e.g. ClockScreen's once-a-minute LaunchedEffect) would be doing that
        // blocking work on the main thread.
        withContext(Dispatchers.IO) {
            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
            )
            val events = mutableListOf<CalendarEvent>()
            try {
                CalendarContract.Instances.query(context.contentResolver, projection, startAtEpochMillis, endAtEpochMillis)
                    ?.use { cursor ->
                        val titleIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                        val beginIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                        val endIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                        val allDayIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                        while (cursor.moveToNext()) {
                            events.add(
                                CalendarEvent(
                                    title = cursor.getString(titleIndex) ?: "",
                                    startAt = Instant.ofEpochMilli(cursor.getLong(beginIndex)),
                                    endAt = Instant.ofEpochMilli(cursor.getLong(endIndex)),
                                    isAllDay = cursor.getInt(allDayIndex) != 0,
                                ),
                            )
                        }
                    }
            } catch (e: SecurityException) {
                // READ_CALENDAR declined - treated the same as "no events" rather than crashing the
                // agent's tool call over a permission the user is free to decline.
                Log.w(TAG, "Calendar read denied: ${e.message}")
            }
            events
        }
}
