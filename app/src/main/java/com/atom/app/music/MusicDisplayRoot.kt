package com.atom.app.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.atom.app.audio.TalkState
import com.atom.app.calendar.CalendarReader
import com.atom.app.display.ClockScreen
import com.atom.app.orb.OrbInputs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private const val POLL_INTERVAL_MS = 5_000L
private const val PROGRESS_TICK_INTERVAL_MS = 1_000L
private val BgColor = Color(0xFF0B0706)

/**
 * The top of the display: shows [ClockScreen] normally, and switches over to [MusicScreen] while
 * something is playing (criterion 4) - [musicController] is null until [SpotifySettings] has a
 * client ID, in which case this is just [ClockScreen] with no polling at all, since there's
 * nothing to show.
 */
@Composable
fun MusicDisplayRoot(
    calendarReader: CalendarReader,
    musicController: MusicController?,
    orbInputs: () -> OrbInputs = { OrbInputs(TalkState.OFF, musicPlaying = false, muted = false, micLevel = 0f) },
    talkState: StateFlow<TalkState> = MutableStateFlow(TalkState.OFF),
) {
    if (musicController == null) {
        ClockScreen(calendarReader, orbInputs = orbInputs, talkState = talkState)
        return
    }

    val screenState = remember { MusicScreenState() }
    var visibility by remember { mutableStateOf(screenState.visibility) }
    var lastKnown by remember { mutableStateOf<NowPlaying?>(null) }
    var lastPolledAtEpochMs by remember { mutableStateOf(0L) }
    var displayedProgressMs by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(musicController) {
        while (true) {
            val result = musicController.nowPlaying()
            (result as? MusicResult.Playing)?.let {
                lastKnown = it.nowPlaying
                lastPolledAtEpochMs = System.currentTimeMillis()
                displayedProgressMs = it.nowPlaying.progressMs
            }
            screenState.onPoll(result)
            visibility = screenState.visibility
            delay(POLL_INTERVAL_MS)
        }
    }
    // Interpolates the progress bar between the slower API polls above, the same way ClockScreen
    // ticks the clock every second while only re-querying the calendar once a minute.
    LaunchedEffect(Unit) {
        while (true) {
            lastKnown?.let { known ->
                if (known.isPlaying) {
                    val elapsed = System.currentTimeMillis() - lastPolledAtEpochMs
                    displayedProgressMs = (known.progressMs + elapsed).coerceAtMost(known.durationMs)
                }
            }
            delay(PROGRESS_TICK_INTERVAL_MS)
        }
    }

    when (visibility) {
        MusicScreenVisibility.CLOCK -> ClockScreen(calendarReader, orbInputs = orbInputs, talkState = talkState)
        MusicScreenVisibility.MUSIC -> {
            val known = lastKnown
            Box(Modifier.fillMaxSize().background(BgColor), contentAlignment = Alignment.CenterStart) {
                if (known == null) {
                    MusicScreenLoading(Modifier.fillMaxSize())
                } else {
                    MusicScreen(
                        nowPlaying = known.copy(progressMs = displayedProgressMs),
                        onPlayPause = {
                            scope.launch {
                                val wasPlaying = lastKnown?.isPlaying == true
                                val result = if (wasPlaying) musicController.pause() else musicController.play()
                                // Updated optimistically, not just left for the next poll (up to
                                // POLL_INTERVAL_MS away) - otherwise a second tap in that window
                                // reads the stale isPlaying and sends the same action again.
                                if (result == MusicResult.Success) lastKnown = lastKnown?.copy(isPlaying = !wasPlaying)
                            }
                        },
                        onNext = { scope.launch { musicController.next() } },
                        onPrevious = { scope.launch { musicController.previous() } },
                        onSeek = { positionMs -> scope.launch { musicController.seekTo(positionMs) } },
                    )
                }
            }
        }
    }
}
