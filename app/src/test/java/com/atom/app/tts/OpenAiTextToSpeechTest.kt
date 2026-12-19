package com.atom.app.tts

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiTextToSpeechTest {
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
    fun `a successful response is handed to play as raw bytes`() = runTest {
        val audioBytes = byteArrayOf(1, 2, 3, 4)
        server.enqueue(MockResponse().setBody(okio.Buffer().write(audioBytes)))
        var playedBytes: ByteArray? = null
        val tts = OpenAiTextToSpeech(
            apiKey = { "test-key" },
            play = { bytes -> playedBytes = bytes; true },
            baseUrl = server.url("/v1/audio/speech").toString(),
        )

        val result = tts.speak("hello")

        assertTrue(result)
        assertArrayEquals(audioBytes, playedBytes)
    }

    @Test
    fun `play's own failure is the speak result`() = runTest {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(byteArrayOf(1))))
        val tts = OpenAiTextToSpeech(
            apiKey = { "test-key" },
            play = { false },
            baseUrl = server.url("/v1/audio/speech").toString(),
        )

        assertFalse(tts.speak("hello"))
    }

    @Test
    fun `an HTTP error response fails without calling play`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error": {"message": "bad key"}}"""))
        var playCalled = false
        val tts = OpenAiTextToSpeech(
            apiKey = { "test-key" },
            play = { playCalled = true; true },
            baseUrl = server.url("/v1/audio/speech").toString(),
        )

        val result = tts.speak("hello")

        assertFalse(result)
        assertFalse(playCalled)
    }

    @Test
    fun `no API key configured fails without a network call`() = runTest {
        val tts = OpenAiTextToSpeech(
            apiKey = { null },
            play = { true },
            baseUrl = server.url("/v1/audio/speech").toString(),
        )

        val result = tts.speak("hello")

        assertFalse(result)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `server unavailable fails rather than throwing`() = runTest {
        val deadServer = MockWebServer()
        deadServer.start()
        val url = deadServer.url("/v1/audio/speech").toString()
        deadServer.shutdown()
        val tts = OpenAiTextToSpeech(apiKey = { "test-key" }, play = { true }, baseUrl = url)

        assertFalse(tts.speak("hello"))
    }
}
