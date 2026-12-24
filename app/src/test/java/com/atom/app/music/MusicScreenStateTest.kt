package com.atom.app.music

import org.junit.Assert.assertEquals
import org.junit.Test

private val PLAYING = MusicResult.Playing(NowPlaying("Song", "Artist", "Album", isPlaying = true, progressMs = 0, durationMs = 1000))
private val PAUSED = MusicResult.Playing(NowPlaying("Song", "Artist", "Album", isPlaying = false, progressMs = 0, durationMs = 1000))

class MusicScreenStateTest {
    @Test
    fun `starts on the clock`() {
        assertEquals(MusicScreenVisibility.CLOCK, MusicScreenState().visibility)
    }

    @Test
    fun `switches to music the instant something starts playing`() {
        val state = MusicScreenState { 0L }

        state.onPoll(PLAYING)

        assertEquals(MusicScreenVisibility.MUSIC, state.visibility)
    }

    @Test
    fun `stays on music for a while after playback stops`() {
        var now = 0L
        val state = MusicScreenState { now }
        state.onPoll(PLAYING)
        state.onPoll(MusicResult.NoActiveDevice) // marks the stop at t=0

        now = RETURN_TO_CLOCK_AFTER_MS - 1
        state.onPoll(MusicResult.NoActiveDevice)

        assertEquals(MusicScreenVisibility.MUSIC, state.visibility)
    }

    @Test
    fun `returns to the clock once the stopped grace period elapses`() {
        var now = 0L
        val state = MusicScreenState { now }
        state.onPoll(PLAYING)
        state.onPoll(MusicResult.NoActiveDevice) // marks the stop at t=0

        now = RETURN_TO_CLOCK_AFTER_MS
        state.onPoll(MusicResult.NoActiveDevice)

        assertEquals(MusicScreenVisibility.CLOCK, state.visibility)
    }

    @Test
    fun `resuming playback before the grace period elapses cancels the return to clock`() {
        var now = 0L
        val state = MusicScreenState { now }
        state.onPoll(PLAYING)

        now = 1000L
        state.onPoll(MusicResult.NoActiveDevice)
        now = RETURN_TO_CLOCK_AFTER_MS - 1
        state.onPoll(PLAYING)
        now = RETURN_TO_CLOCK_AFTER_MS + 999
        state.onPoll(MusicResult.NoActiveDevice)

        // The grace period restarts from the second stop, not the first - still within it.
        assertEquals(MusicScreenVisibility.MUSIC, state.visibility)
    }

    @Test
    fun `a paused track counts as stopped for visibility purposes`() {
        var now = 0L
        val state = MusicScreenState { now }
        state.onPoll(PLAYING)
        state.onPoll(PAUSED) // marks the stop at t=0

        now = RETURN_TO_CLOCK_AFTER_MS
        state.onPoll(PAUSED)

        assertEquals(MusicScreenVisibility.CLOCK, state.visibility)
    }

    @Test
    fun `an error result never switches away from the clock on its own`() {
        val state = MusicScreenState { 0L }

        state.onPoll(MusicResult.SignedOut)

        assertEquals(MusicScreenVisibility.CLOCK, state.visibility)
    }
}
