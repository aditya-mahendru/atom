package com.atom.app.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.graphics.graphicsLayer
import com.atom.app.audio.TalkState
import com.atom.app.calendar.CalendarReader
import com.atom.app.display.ClockScreen
import com.atom.app.display.FADE_MS
import com.atom.app.display.FadeEasing
import com.atom.app.display.displayAlphaAt
import com.atom.app.orb.OrbCanvas
import com.atom.app.orb.OrbInputs
import java.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private const val POLL_INTERVAL_MS = 5_000L
private const val PROGRESS_TICK_INTERVAL_MS = 1_000L
// Night dimming only changes at the 22:00/06:00 boundary (see NightDimming.kt) - no need for
// ClockScreen's own per-second tick to track it here.
private const val NIGHT_DIM_POLL_INTERVAL_MS = 60_000L
private val BgColor = Color(0xFF0B0706)
// Matches design/atom-display-prototype.html's own
// body[data-view=music]:not([data-talk=off]) #music{opacity:.38} - the now-playing content dims
// out of the way, rather than disappearing outright, while Atom is listening/thinking/speaking.
private const val MUSIC_TALKING_DIM_ALPHA = 0.38f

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
    clock: Clock = Clock.systemDefaultZone(),
) {
    if (musicController == null) {
        ClockScreen(calendarReader, clock = clock, orbInputs = orbInputs, talkState = talkState)
        return
    }

    val screenState = remember { MusicScreenState() }
    var visibility by remember { mutableStateOf(screenState.visibility) }
    var lastKnown by remember { mutableStateOf<NowPlaying?>(null) }
    var lastPolledAtEpochMs by remember { mutableStateOf(0L) }
    var displayedProgressMs by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()

    val devicePickerState = remember { DevicePickerState() }
    var showDevicePicker by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<SpotifyDevice>>(emptyList()) }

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
            // Polled on the same cadence as nowPlaying, not just while the device picker is open -
            // otherwise the active-device name next to the controls would be stuck on "Choose a
            // device" until the picker was opened once, and go stale again as soon as it closed.
            (musicController.listDevices() as? MusicResult.Devices)?.let {
                devices = it.devices
                devicePickerState.onDevicesPolled(it.devices)
            }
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

    val talk by talkState.collectAsState()
    val isMusicView = visibility == MusicScreenVisibility.MUSIC
    // Mirrors design/atom-display-prototype.html's own
    // body[data-view=music]:not([data-talk=off]) #music{opacity:.38}.
    val musicTalkDimAlpha by animateFloatAsState(
        if (isMusicView && talk != TalkState.OFF) MUSIC_TALKING_DIM_ALPHA else 1f,
        tween(FADE_MS, easing = FadeEasing),
        label = "musicTalkDim",
    )

    // ClockScreen's own Box.alpha(dimAlpha) only covers the clock text/events it draws itself -
    // the shared orb below is hoisted out of that Box, so it needs this applied directly or it'd
    // stay at full brightness all night regardless of which screen is showing.
    var nightDimAlpha by remember { mutableStateOf(1f) }
    LaunchedEffect(clock) {
        while (true) {
            nightDimAlpha = displayAlphaAt(clock.instant().atZone(clock.zone).toLocalTime())
            delay(NIGHT_DIM_POLL_INTERVAL_MS)
        }
    }

    // One persistent orb shared between both screens (mirrors the prototype's own #slot, which
    // likewise sits behind #clock and #music alike, just repositioned by CSS) - recreating it per
    // screen would tear down its GL context and animation state on every switch, instead of
    // letting OrbState.update ease it smoothly between the clock and music slot positions.
    Box(Modifier.fillMaxSize().background(BgColor)) {
        OrbCanvas(
            inputsProvider = orbInputs,
            isMusicView = isMusicView,
            modifier = Modifier.fillMaxSize().graphicsLayer(alpha = nightDimAlpha),
        )
        Crossfade(
            targetState = visibility,
            animationSpec = tween(FADE_MS, easing = FadeEasing),
            label = "clockMusicCrossfade",
        ) { shown ->
            when (shown) {
                MusicScreenVisibility.CLOCK ->
                    ClockScreen(calendarReader, clock = clock, orbInputs = orbInputs, talkState = talkState, renderBackground = false)
                MusicScreenVisibility.MUSIC -> {
                    val known = lastKnown
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        Box(Modifier.fillMaxSize().graphicsLayer(alpha = musicTalkDimAlpha), contentAlignment = Alignment.CenterStart) {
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
                                    activeDeviceName = devices.firstOrNull { it.isActive }?.name,
                                    onOpenDevices = { showDevicePicker = true },
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = showDevicePicker,
                            enter = fadeIn(tween(FADE_MS, easing = FadeEasing)),
                            exit = fadeOut(tween(FADE_MS, easing = FadeEasing)),
                        ) {
                            DevicePickerSheet(
                                devices = devices,
                                statusFor = devicePickerState::statusFor,
                                onSelect = { device ->
                                    devicePickerState.markPending(device.id)
                                    scope.launch { musicController.transferPlayback(device.id) }
                                },
                                onVolumeChange = { device, percent -> scope.launch { musicController.setVolume(device.id, percent) } },
                                onDismiss = { showDevicePicker = false },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}
