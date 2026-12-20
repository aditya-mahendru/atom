package com.atom.app.speech

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val SAMPLE_RATE_HZ = 16_000

class WhisperSpeechToTextTest {
    private lateinit var server: MockWebServer

    private fun loudAudio() = ShortArray(SAMPLE_RATE_HZ) { if (it % 2 == 0) 20_000 else -20_000 }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sttAgainst(server: MockWebServer, client: OkHttpClient = OkHttpClient()) =
        WhisperSpeechToText(apiKey = { "test-key" }, client = client, baseUrl = server.url("/v1/audio/transcriptions").toString())

    @Test
    fun `silent audio never makes a network call`() = runTest {
        val stt = sttAgainst(server)
        val result = stt.transcribe(ShortArray(SAMPLE_RATE_HZ), SAMPLE_RATE_HZ)

        assertEquals(TranscriptionResult.Silence, result)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a successful response is parsed as Success`() = runTest {
        server.enqueue(MockResponse().setBody("""{"text": "turn on the lights"}"""))
        val stt = sttAgainst(server)

        val result = stt.transcribe(loudAudio(), SAMPLE_RATE_HZ)

        assertEquals(TranscriptionResult.Success("turn on the lights"), result)
    }

    @Test
    fun `the transcription request pins the language to English`() = runTest {
        server.enqueue(MockResponse().setBody("""{"text": "turn on the lights"}"""))
        val stt = sttAgainst(server)

        stt.transcribe(loudAudio(), SAMPLE_RATE_HZ)

        val request = server.takeRequest()
        assertTrue(request.body.readUtf8().contains("name=\"language\"\r\n\r\nen"))
    }

    @Test
    fun `an HTTP error response surfaces the API's error message`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(401).setBody("""{"error": {"message": "Incorrect API key provided"}}"""),
        )
        val stt = sttAgainst(server)

        val result = stt.transcribe(loudAudio(), SAMPLE_RATE_HZ)

        assertTrue(result is TranscriptionResult.NetworkError)
        assertTrue((result as TranscriptionResult.NetworkError).message.contains("Incorrect API key provided"))
    }

    @Test
    fun `a slow response times out`() = runTest {
        server.enqueue(MockResponse().setBody("""{"text": "too slow"}""").setBodyDelay(2, TimeUnit.SECONDS))
        val shortTimeoutClient = OkHttpClient.Builder().readTimeout(100, TimeUnit.MILLISECONDS).build()
        val stt = sttAgainst(server, shortTimeoutClient)

        val result = stt.transcribe(loudAudio(), SAMPLE_RATE_HZ)

        assertEquals(TranscriptionResult.Timeout, result)
    }

    @Test
    fun `server unavailable is a network error, not a timeout`() = runTest {
        val deadServer = MockWebServer()
        deadServer.start()
        val url = deadServer.url("/v1/audio/transcriptions").toString()
        deadServer.shutdown()
        val stt = WhisperSpeechToText(apiKey = { "test-key" }, baseUrl = url)

        val result = stt.transcribe(loudAudio(), SAMPLE_RATE_HZ)

        assertTrue(result is TranscriptionResult.NetworkError)
    }
}
