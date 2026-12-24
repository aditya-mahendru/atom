package com.atom.app.music

/** Spotify's own token response shape, both for the initial code exchange and a refresh. */
data class SpotifyTokens(
    val accessToken: String,
    val refreshToken: String,
    /** Epoch milliseconds this access token stops being valid at, not a duration - comparing
     * against a clock is simpler and can't drift from when the token was actually minted. */
    val expiresAtEpochMs: Long,
)
