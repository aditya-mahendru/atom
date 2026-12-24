package com.atom.app.music

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpotifyTokenExchangeTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `a successful code exchange returns the parsed tokens with an absolute expiry`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"access_token": "access-1", "refresh_token": "refresh-1", "expires_in": 3600}""",
            ),
        )

        val result = SpotifyTokenExchange.exchangeCode(
            clientId = "client",
            redirectUri = "atom://spotify-callback",
            code = "auth-code",
            codeVerifier = "verifier",
            clock = { 1_000_000L },
            tokenUrl = server.url("/api/token").toString(),
        )

        assertEquals(
            TokenResult.Success(SpotifyTokens("access-1", "refresh-1", 1_000_000L + 3_600_000L)),
            result,
        )
    }

    @Test
    fun `refresh carries over the existing refresh token when Spotify omits a new one`() = runTest {
        server.enqueue(MockResponse().setBody("""{"access_token": "access-2", "expires_in": 3600}"""))

        val result = SpotifyTokenExchange.refresh(
            clientId = "client",
            existingRefreshToken = "refresh-1",
            clock = { 0L },
            tokenUrl = server.url("/api/token").toString(),
        )

        assertEquals(TokenResult.Success(SpotifyTokens("access-2", "refresh-1", 3_600_000L)), result)
    }

    @Test
    fun `an error response becomes a Failure, not a thrown exception`() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error": "invalid_grant"}"""))

        val result = SpotifyTokenExchange.refresh(
            clientId = "client",
            existingRefreshToken = "revoked-token",
            tokenUrl = server.url("/api/token").toString(),
        )

        assertTrue(result is TokenResult.Failure)
    }

    @Test
    fun `a 200 with an unparseable body becomes a Failure, not a thrown exception`() = runTest {
        server.enqueue(MockResponse().setBody("<html>captive portal</html>"))

        val result = SpotifyTokenExchange.refresh(
            clientId = "client",
            existingRefreshToken = "refresh-1",
            tokenUrl = server.url("/api/token").toString(),
        )

        assertTrue(result is TokenResult.Failure)
    }

    @Test
    fun `an unreachable server becomes a Failure`() = runTest {
        server.shutdown()

        val result = SpotifyTokenExchange.refresh(
            clientId = "client",
            existingRefreshToken = "refresh-1",
            tokenUrl = server.url("/api/token").toString(),
        )

        assertTrue(result is TokenResult.Failure)
    }
}
