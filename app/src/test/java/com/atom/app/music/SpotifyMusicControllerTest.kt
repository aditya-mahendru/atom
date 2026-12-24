package com.atom.app.music

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val VALID_TOKENS_EXPIRY = 9_999_999_999_999L

class SpotifyMusicControllerTest {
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

    private fun controllerAgainst(tokens: SpotifyTokens? = SpotifyTokens("access", "refresh", VALID_TOKENS_EXPIRY)) =
        SpotifyMusicController(
            tokenStore = FakeTokenStorage(tokens),
            clientId = "client",
            clock = { 0L },
            baseUrl = server.url("/v1").toString(),
            tokenUrl = server.url("/api/token").toString(),
        )

    @Test
    fun `signed out (no stored tokens) is reported without any network call`() = runTest {
        val controller = controllerAgainst(tokens = null)

        assertEquals(MusicResult.SignedOut, controller.nowPlaying())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a playing track is parsed with title, artist, album and progress`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"is_playing": true, "progress_ms": 42000,
                   "item": {"name": "Song", "duration_ms": 200000,
                            "artists": [{"name": "Artist"}], "album": {"name": "Album"}}}""",
            ),
        )

        val result = controllerAgainst().nowPlaying()

        assertEquals(
            MusicResult.Playing(NowPlaying("Song", "Artist", "Album", isPlaying = true, progressMs = 42000, durationMs = 200000)),
            result,
        )
    }

    @Test
    fun `204 No Content means nothing is playing anywhere on the account`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(MusicResult.NoActiveDevice, controllerAgainst().nowPlaying())
    }

    @Test
    fun `404 on a control action means no active device`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))

        assertEquals(MusicResult.NoActiveDevice, controllerAgainst().play())
    }

    @Test
    fun `a successful control action reports Success`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        assertEquals(MusicResult.Success, controllerAgainst().pause())
    }

    @Test
    fun `seek sends the target position as a query parameter`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        controllerAgainst().seekTo(30_000)

        assertEquals("/v1/me/player/seek?position_ms=30000", server.takeRequest().path)
    }

    @Test
    fun `429 is reported as rate limited`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))

        assertEquals(MusicResult.RateLimited, controllerAgainst().nowPlaying())
    }

    @Test
    fun `an unreachable server is reported as a network error`() = runTest {
        server.shutdown()

        assertEquals(MusicResult.NetworkError, controllerAgainst().nowPlaying())
    }

    @Test
    fun `an unexpected error status is reported with the status code`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))

        assertEquals(MusicResult.UnknownError("Spotify API returned 500"), controllerAgainst().nowPlaying())
    }

    @Test
    fun `a 200 with an unparseable body is reported as an UnknownError, not a thrown exception`() = runTest {
        server.enqueue(MockResponse().setBody("<html>captive portal</html>"))

        val result = controllerAgainst().nowPlaying()

        assertTrue(result is MusicResult.UnknownError)
    }

    @Test
    fun `an expired access token is refreshed before the request is sent`() = runTest {
        server.enqueue(MockResponse().setBody("""{"access_token": "fresh", "refresh_token": "refresh", "expires_in": 3600}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        val controller = controllerAgainst(SpotifyTokens("stale", "refresh", expiresAtEpochMs = -1))

        val result = controller.nowPlaying()

        assertEquals(MusicResult.NoActiveDevice, result)
        server.takeRequest() // the token refresh
        val apiRequest = server.takeRequest()
        assertEquals("Bearer fresh", apiRequest.getHeader("Authorization"))
    }

    @Test
    fun `a 401 despite a seemingly-valid token refreshes once and retries`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody("""{"access_token": "fresh", "refresh_token": "refresh", "expires_in": 3600}"""))
        server.enqueue(MockResponse().setResponseCode(204))

        val result = controllerAgainst().play()

        assertEquals(MusicResult.Success, result)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a refresh token Spotify rejects is reported as signed out, not retried further`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error": "invalid_grant"}"""))

        val result = controllerAgainst().play()

        assertEquals(MusicResult.SignedOut, result)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a 401 after an expiry-triggered refresh retries with the just-rotated refresh token`() = runTest {
        // The startup refresh rotates the refresh token ("refresh" -> "rotated"); the API call
        // with the resulting access token still comes back 401, forcing a second refresh - which
        // must use "rotated", the one just saved, not the stale "refresh" read at the start.
        server.enqueue(MockResponse().setBody("""{"access_token": "fresh1", "refresh_token": "rotated", "expires_in": 3600}"""))
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody("""{"access_token": "fresh2", "refresh_token": "rotated2", "expires_in": 3600}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        val controller = controllerAgainst(SpotifyTokens("stale", "refresh", expiresAtEpochMs = -1))

        val result = controller.play()

        assertEquals(MusicResult.Success, result)
        server.takeRequest() // the startup refresh, using "refresh"
        server.takeRequest() // the 401'd API call
        val secondRefresh = server.takeRequest()
        assertTrue(secondRefresh.body.readUtf8().contains("refresh_token=rotated&"))
    }

    @Test
    fun `listDevices parses the device list, marking the active one and nulling volume where unsupported`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"devices": [
                     {"id": "a", "name": "Pixel 7", "type": "Smartphone", "is_active": true,
                      "is_restricted": false, "volume_percent": 80, "supports_volume": true},
                     {"id": "b", "name": "Office Speaker", "type": "Speaker", "is_active": false,
                      "is_restricted": false, "volume_percent": 50, "supports_volume": false}
                   ]}""",
            ),
        )

        val result = controllerAgainst().listDevices()

        assertEquals(
            MusicResult.Devices(
                listOf(
                    SpotifyDevice("a", "Pixel 7", "Smartphone", isActive = true, isRestricted = false, volumePercent = 80),
                    SpotifyDevice("b", "Office Speaker", "Speaker", isActive = false, isRestricted = false, volumePercent = null),
                ),
            ),
            result,
        )
    }

    @Test
    fun `listDevices drops devices Spotify sends with no id - there's nothing to select`() = runTest {
        server.enqueue(MockResponse().setBody("""{"devices": [{"name": "Mystery", "type": "Speaker"}]}"""))

        val result = controllerAgainst().listDevices()

        assertEquals(MusicResult.Devices(emptyList()), result)
    }

    @Test
    fun `a 200 with an unparseable device list body becomes an UnknownError, not a thrown exception`() = runTest {
        server.enqueue(MockResponse().setBody("<html>captive portal</html>"))

        assertTrue(controllerAgainst().listDevices() is MusicResult.UnknownError)
    }

    @Test
    fun `transferPlayback PUTs the device id as a JSON body and reports Success`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        val result = controllerAgainst().transferPlayback("device-123")

        assertEquals(MusicResult.Success, result)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/v1/me/player", request.path)
        assertEquals("""{"device_ids":["device-123"],"play":true}""", request.body.readUtf8())
    }

    @Test
    fun `transferring to a device Spotify can't find reports no active device`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))

        assertEquals(MusicResult.NoActiveDevice, controllerAgainst().transferPlayback("gone"))
    }

    @Test
    fun `setVolume sends the percent and device id as query parameters`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        val result = controllerAgainst().setVolume("device-123", 65)

        assertEquals(MusicResult.Success, result)
        assertEquals("/v1/me/player/volume?volume_percent=65&device_id=device-123", server.takeRequest().path)
    }

    @Test
    fun `setVolume URL-encodes a device id instead of splicing it into the query string raw`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        controllerAgainst().setVolume("weird id&with=chars", 50)

        assertEquals("/v1/me/player/volume?volume_percent=50&device_id=weird+id%26with%3Dchars", server.takeRequest().path)
    }
}
