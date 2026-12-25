package com.atom.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SpotifyLoginActivityTest {
    @Test
    fun `the failure message never surfaces Spotify's raw token-endpoint response body`() {
        // A realistic TokenResult.Failure.message - what SpotifyTokenExchange would actually
        // produce from a rejected token request. SPOTIFY_SIGN_IN_FAILURE_MESSAGE is a plain
        // constant that never reads it, so this asserts the constant itself can't regress into
        // echoing text shaped like this.
        val rawResponseBody =
            """Spotify token endpoint returned 400: {"error":"invalid_grant","error_description":"secret-looking-body"}"""

        assertFalse(SPOTIFY_SIGN_IN_FAILURE_MESSAGE.contains(rawResponseBody))
        assertFalse(SPOTIFY_SIGN_IN_FAILURE_MESSAGE.contains("invalid_grant"))
        assertEquals("Spotify sign-in failed. Try again.", SPOTIFY_SIGN_IN_FAILURE_MESSAGE)
    }
}
