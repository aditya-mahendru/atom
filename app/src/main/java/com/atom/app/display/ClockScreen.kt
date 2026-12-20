package com.atom.app.display

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atom.app.calendar.CalendarEvent
import com.atom.app.calendar.CalendarReader
import com.atom.app.calendar.upcomingEvents
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.delay

// Matches design/atom-display-prototype.html's own palette.
private val BgColor = Color(0xFF0B0706)
private val InkColor = Color(0xFFF7EBE0)
private val DimColor = Color(0xFFB09C8D)
private val LineColor = Color(0xFF3A2A22)
private val OrangeColor = Color(0xFFFF9838)

private val EVENT_LOOKAHEAD: Duration = Duration.ofDays(14)
private const val CALENDAR_REFRESH_INTERVAL_MS = 60_000L
private const val CLOCK_TICK_INTERVAL_MS = 1_000L

/**
 * The passive clock/calendar display - time, date, the next three upcoming events with a
 * countdown on the soonest one, "Nothing else today" when there's nothing left. The particle orb
 * itself is story #17's scope, not this one; the space it'll occupy is just background for now.
 */
@Composable
fun ClockScreen(calendarReader: CalendarReader, clock: Clock = Clock.systemDefaultZone()) {
    var now by remember { mutableStateOf(clock.instant()) }
    var fetchedEvents by remember { mutableStateOf<List<CalendarEvent>>(emptyList()) }

    LaunchedEffect(clock) {
        while (true) {
            now = clock.instant()
            delay(CLOCK_TICK_INTERVAL_MS)
        }
    }
    // Refreshed far less often than the clock itself ticks: event *times* only matter at minute
    // granularity, and re-querying the calendar provider every second would be wasteful - this is
    // what "updates by itself, including when events change" actually needs, not sub-second polling.
    LaunchedEffect(calendarReader, clock) {
        while (true) {
            val from = clock.instant().minus(Duration.ofDays(1)).toEpochMilli()
            val to = clock.instant().plus(EVENT_LOOKAHEAD).toEpochMilli()
            fetchedEvents = calendarReader.eventsBetween(from, to)
            delay(CALENDAR_REFRESH_INTERVAL_MS)
        }
    }

    val zone = clock.zone
    // Not limited here: clockStateAt caps it to the first three AFTER filtering to today, so an
    // event tomorrow doesn't take one of today's three slots.
    val candidates = upcomingEvents(fetchedEvents, now, zone, limit = Int.MAX_VALUE)
    val state = clockStateAt(now, zone, candidates)
    val offset = burnInOffsetFor(now.atZone(zone).minute)
    val dimAlpha = displayAlphaAt(now.atZone(zone).toLocalTime())

    ClockSceneContent(state, offset, dimAlpha)
}

@Composable
private fun ClockSceneContent(state: ClockState, offset: BurnInOffset, dimAlpha: Float) {
    val isLandscape = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

    Box(
        Modifier
            .fillMaxSize()
            .background(BgColor)
            .alpha(dimAlpha),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.offset(x = offset.xDp.dp, y = offset.yDp.dp)) {
            if (isLandscape) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1.15f)) { TimeAndDate(state) }
                    Box(Modifier.weight(1f)) { EventsList(state.events) }
                }
            } else {
                Column(Modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    TimeAndDate(state)
                    Spacer(Modifier.height(32.dp))
                    EventsList(state.events)
                }
            }
        }
    }
}

@Composable
private fun TimeAndDate(state: ClockState) {
    Column {
        Text(state.time, color = InkColor, fontSize = 96.sp, fontWeight = FontWeight.Light)
        Text(state.date, color = DimColor, fontSize = 22.sp)
    }
}

@Composable
private fun EventsList(events: List<DisplayEvent>) {
    Column(Modifier.fillMaxWidth()) {
        if (events.isEmpty()) {
            Text("Nothing else today", color = DimColor, fontSize = 20.sp)
            return
        }
        events.forEachIndexed { index, event ->
            if (index > 0) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(LineColor))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
                val color = if (index == 0) InkColor else DimColor
                Text(event.time, color = color, fontSize = 20.sp, modifier = Modifier.padding(end = 12.dp))
                Column {
                    Text(event.name, color = color, fontSize = 20.sp)
                    event.countdown?.let { Text(it, color = OrangeColor, fontSize = 15.sp) }
                }
            }
        }
    }
}
