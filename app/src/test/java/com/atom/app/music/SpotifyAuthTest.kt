package com.atom.app.music

import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyAuthTest {
    @Test
    fun `generated verifiers are 128 characters from the allowed PKCE character set`() {
        val verifier = SpotifyAuth.generateCodeVerifier()

        assertEquals(128, verifier.length)
        assertTrue(verifier.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test
    fun `two generated verifiers differ`() {
        assertTrue(SpotifyAuth.generateCodeVerifier() != SpotifyAuth.generateCodeVerifier())
    }

    @Test
    fun `code challenge is the URL-safe unpadded base64 of the SHA-256 of the verifier`() {
        val verifier = "test-verifier-1234567890"
        val expectedDigest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8))
        val expected = Base64.getUrlEncoder().withoutPadding().encodeToString(expectedDigest)

        assertEquals(expected, SpotifyAuth.codeChallenge(verifier))
    }

    @Test
    fun `code challenge has no base64 padding or unsafe URL characters`() {
        val challenge = SpotifyAuth.codeChallenge(SpotifyAuth.generateCodeVerifier())

        assertTrue(challenge.none { it == '=' || it == '+' || it == '/' })
    }

    @Test
    fun `authorization URL includes the required PKCE and scope parameters`() {
        val url = SpotifyAuth.authorizationUrl(
            clientId = "abc123",
            redirectUri = "atom://spotify-callback",
            codeVerifier = "verifier",
            state = "xyz",
        )

        assertTrue(url.startsWith("https://accounts.spotify.com/authorize?response_type=code"))
        assertTrue(url.contains("client_id=abc123"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("code_challenge=${SpotifyAuth.codeChallenge("verifier")}"))
        assertTrue(url.contains("state=xyz"))
        assertTrue(url.contains("redirect_uri=atom%3A%2F%2Fspotify-callback"))
        assertTrue(url.contains("scope=user-read-playback-state"))
    }
}
