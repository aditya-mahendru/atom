package com.atom.app.music

/** What's currently playing, enough to render the music screen and keep its progress bar in step. */
data class NowPlaying(
    val title: String,
    val artist: String,
    val album: String,
    val isPlaying: Boolean,
    val progressMs: Long,
    val durationMs: Long,
)

/** One of the account's available Spotify Connect devices, as listed by `GET /me/player/devices` -
 * story 19's device picker and the voice "play this on my X" tool work from this. */
data class SpotifyDevice(
    val id: String,
    val name: String,
    val type: String,
    val isActive: Boolean,
    /** Restricted devices (Spotify's own term) are shown but can't be selected - criterion 3. */
    val isRestricted: Boolean,
    /** Null where the device doesn't support remote volume control at all (criterion 4), as
     * opposed to 0 - a real, controllable volume that just happens to be silent. */
    val volumePercent: Int?,
)

/** The result of asking what's playing, or of a control action - every way this can fail that the
 * music screen and agent tools need to tell apart and handle distinctly. */
sealed interface MusicResult {
    data class Playing(val nowPlaying: NowPlaying) : MusicResult
    /** A control action (play/pause/next/previous/seek/transfer/volume) succeeded - Spotify's own
     * API returns no further detail for these (204 No Content), so there's nothing more to report. */
    data object Success : MusicResult
    data class Devices(val devices: List<SpotifyDevice>) : MusicResult
    /** Signed in and reachable, but nothing is currently playing anywhere on the account. */
    data object NoActiveDevice : MusicResult
    /** The stored refresh token itself was rejected - the user needs to sign in again, not just
     * wait for an automatic token refresh (which [SpotifyMusicController] already retries once). */
    data object SignedOut : MusicResult
    data object RateLimited : MusicResult
    data object NetworkError : MusicResult
    data class UnknownError(val message: String) : MusicResult
}

/** Playback control, independent of which service actually plays the audio - mirrors
 * [com.atom.app.speech.SpeechToText]/[com.atom.app.tts.TextToSpeech]'s one-interface-per-concern
 * shape so the agent tools and the music screen never depend on Spotify specifically. */
interface MusicController {
    suspend fun nowPlaying(): MusicResult
    suspend fun play(): MusicResult
    suspend fun pause(): MusicResult
    suspend fun next(): MusicResult
    suspend fun previous(): MusicResult
    suspend fun seekTo(positionMs: Long): MusicResult
    suspend fun listDevices(): MusicResult
    suspend fun transferPlayback(deviceId: String): MusicResult
    suspend fun setVolume(deviceId: String, percent: Int): MusicResult
}
