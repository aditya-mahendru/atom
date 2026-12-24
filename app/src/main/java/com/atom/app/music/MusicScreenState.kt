package com.atom.app.music

/** "A few minutes" per story 18's criterion 4 - long enough that skipping a track or a brief ad
 * doesn't flicker the display back to the clock and immediately forward again. */
const val RETURN_TO_CLOCK_AFTER_MS = 3 * 60 * 1000L

enum class MusicScreenVisibility { CLOCK, MUSIC }

/**
 * A pure state machine, polled with whatever [MusicController.nowPlaying] last returned: shows
 * the music screen the moment something starts playing, and holds it for [RETURN_TO_CLOCK_AFTER_MS]
 * after playback stops before giving up and returning to the clock - "stops" covers every
 * non-playing result (paused, no active device, signed out, or an error), not just a graceful
 * pause, since the screen has nothing useful to show either way.
 */
class MusicScreenState(private val clock: () -> Long = System::currentTimeMillis) {
    private var stoppedAtEpochMs: Long? = null

    var visibility: MusicScreenVisibility = MusicScreenVisibility.CLOCK
        private set

    fun onPoll(result: MusicResult) {
        val isPlaying = (result as? MusicResult.Playing)?.nowPlaying?.isPlaying == true
        if (isPlaying) {
            stoppedAtEpochMs = null
            visibility = MusicScreenVisibility.MUSIC
            return
        }
        val stoppedAt = stoppedAtEpochMs ?: clock().also { stoppedAtEpochMs = it }
        if (visibility == MusicScreenVisibility.MUSIC && clock() - stoppedAt >= RETURN_TO_CLOCK_AFTER_MS) {
            visibility = MusicScreenVisibility.CLOCK
        }
    }
}
