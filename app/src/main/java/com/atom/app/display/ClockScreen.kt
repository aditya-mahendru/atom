package com.atom.app.display

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atom.app.audio.TalkState
import com.atom.app.calendar.CalendarEvent
import com.atom.app.calendar.CalendarReader
import com.atom.app.calendar.upcomingEvents
import com.atom.app.orb.OrbCanvas
import com.atom.app.orb.OrbInputs
import com.atom.app.ui.AtomColors
import com.atom.app.ui.AtomDisplayFontFamily
import com.atom.app.ui.GlassCard
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// Matches design/atom-display-prototype.html's own `.fade` transition: opacity/visibility ease
// over .6s, transform over .8s, both on the same cubic-bezier(.2,.8,.2,1) curve. Internal (not
// private) so MusicDisplayRoot's own clock<->music cross-fade uses this exact same curve too.
internal const val FADE_MS = 600
private const val TRANSFORM_MS = 800
internal val FadeEasing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

private val BgColor = AtomColors.Background
private val InkColor = AtomColors.Ink
private val DimColor = AtomColors.Dim
private val LineColor = AtomColors.Line
private val OrangeColor = AtomColors.Orange

private val EVENT_LOOKAHEAD: Duration = Duration.ofDays(14)
private const val CALENDAR_REFRESH_INTERVAL_MS = 60_000L
private const val CLOCK_TICK_INTERVAL_MS = 1_000L

/**
 * The passive clock/calendar display - time, date, the next three upcoming events with a
 * countdown on the soonest one, "Nothing else today" when there's nothing left - plus the
 * particle orb (story #17) as a background layer. [orbInputs] defaults to an inert, idle orb
 * (used by previews/tests that don't care about it); the real app supplies live state.
 */
@Composable
fun ClockScreen(
    calendarReader: CalendarReader,
    clock: Clock = Clock.systemDefaultZone(),
    orbInputs: () -> OrbInputs = { OrbInputs(TalkState.OFF, musicPlaying = false, muted = false, micLevel = 0f) },
    talkState: StateFlow<TalkState> = MutableStateFlow(TalkState.OFF),
    // False when a caller (MusicDisplayRoot) is already hosting one persistent OrbCanvas shared
    // with MusicScreen - recreating it per-screen would lose the orb's own continuous animation
    // state and GL context every time the screen switches, instead of letting it glide smoothly
    // between the clock and music slot positions the way OrbState.update already supports.
    renderBackground: Boolean = true,
) {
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
    val talk by talkState.collectAsState()

    ClockSceneContent(state, offset, dimAlpha, orbInputs, talk, renderBackground)
}

@Composable
private fun ClockSceneContent(
    state: ClockState,
    offset: BurnInOffset,
    dimAlpha: Float,
    orbInputs: () -> OrbInputs,
    talk: TalkState,
    renderBackground: Boolean,
) {
    val isLandscape = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    // Mirrors design/atom-display-prototype.html: the big clock/events yield to the orb and a
    // small corner readout takes over while Atom is listening/thinking/speaking, both as a
    // smooth cross-fade+morph rather than an instant swap.
    val talking = talk != TalkState.OFF
    val clockAlpha by animateFloatAsState(if (talking) 0f else 1f, tween(FADE_MS, easing = FadeEasing), label = "clockAlpha")
    val clockScale by animateFloatAsState(if (talking) 0.96f else 1f, tween(TRANSFORM_MS, easing = FadeEasing), label = "clockScale")
    val miniAlpha by animateFloatAsState(if (talking) 1f else 0f, tween(FADE_MS, easing = FadeEasing), label = "miniAlpha")

    Box(
        Modifier
            .fillMaxSize()
            .let { if (renderBackground) it.background(BgColor) else it }
            .alpha(dimAlpha),
        contentAlignment = Alignment.Center,
    ) {
        if (renderBackground) {
            OrbCanvas(inputsProvider = orbInputs, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier
                .offset(x = offset.xDp.dp, y = offset.yDp.dp)
                .graphicsLayer(alpha = clockAlpha, scaleX = clockScale, scaleY = clockScale),
        ) {
            if (isLandscape) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassCard(Modifier.weight(1.15f)) { Box(Modifier.padding(28.dp)) { TimeAndDate(state) } }
                    GlassCard(Modifier.weight(1f)) { Box(Modifier.padding(24.dp)) { EventsList(state.events) } }
                }
            } else {
                Column(Modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    GlassCard { Box(Modifier.padding(28.dp)) { TimeAndDate(state) } }
                    Spacer(Modifier.height(20.dp))
                    GlassCard(Modifier.fillMaxWidth()) { Box(Modifier.padding(24.dp)) { EventsList(state.events) } }
                }
            }
        }
        MiniClock(state.time, state.events.firstOrNull(), Modifier.align(Alignment.TopStart).graphicsLayer(alpha = miniAlpha))
    }
}

// Matches design/atom-display-prototype.html's own font-variant-numeric:tabular-nums, applied
// everywhere a clock-like time string is shown, so digits don't jitter as they change.
private val TabularNums = TextStyle(fontFeatureSettings = "tnum")

@Composable
private fun MiniClock(time: String, nextEvent: DisplayEvent?, modifier: Modifier = Modifier) {
    // Mirrors the prototype's tick(): #mini shows the time plus the next event as "name at time".
    Row(modifier.padding(start = 24.dp, top = 18.dp), verticalAlignment = Alignment.Bottom) {
        Text(time, color = InkColor, fontSize = 20.sp, style = TabularNums)
        miniClockSubtitle(nextEvent)?.let {
            Text(
                it,
                color = DimColor,
                fontSize = 15.sp,
                style = TabularNums,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

@Composable
private fun TimeAndDate(state: ClockState) {
    Column {
        Text(
            state.time,
            color = InkColor,
            fontSize = 96.sp,
            fontFamily = AtomDisplayFontFamily,
            style = TabularNums,
        )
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
                Text(event.time, color = color, fontSize = 20.sp, style = TabularNums, modifier = Modifier.padding(end = 12.dp))
                Column {
                    Text(event.name, color = color, fontSize = 20.sp)
                    event.countdown?.let { Text(it, color = OrangeColor, fontSize = 15.sp) }
                }
            }
        }
    }
}
