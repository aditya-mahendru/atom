package com.atom.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TranscriptionResultTest {
    @Test
    fun `logSafeSummary never includes the transcribed text`() {
        val result = TranscriptionResult.Success("turn on the living room lights")

        val summary = result.logSafeSummary()

        assertEquals("Success(30 chars)", summary)
        assertFalse(summary.contains("lights"))
    }

    @Test
    fun `logSafeSummary never includes a network error's raw message`() {
        val result = TranscriptionResult.NetworkError("HTTP 401: Incorrect API key provided: sk-...abcd")

        val summary = result.logSafeSummary()

        assertEquals("NetworkError", summary)
        assertFalse(summary.contains("sk-"))
    }

    @Test
    fun `logSafeSummary for Silence and Timeout`() {
        assertEquals("Silence", TranscriptionResult.Silence.logSafeSummary())
        assertEquals("Timeout", TranscriptionResult.Timeout.logSafeSummary())
    }
}
