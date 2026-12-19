package com.atom.app.tts

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackTextToSpeechTest {
    @Test
    fun `falls back to the fallback only when the primary fails`() = runTest {
        val primary = FakeTextToSpeech(succeeds = false)
        val fallback = FakeTextToSpeech(succeeds = true)
        val tts = FallbackTextToSpeech(primary, fallback)

        val result = tts.speak("hello")

        assertTrue(result)
        assertEquals(listOf("hello"), fallback.spoken)
    }

    @Test
    fun `the fallback is never called when the primary succeeds`() = runTest {
        val primary = FakeTextToSpeech(succeeds = true)
        val fallback = FakeTextToSpeech(succeeds = true)
        val tts = FallbackTextToSpeech(primary, fallback)

        tts.speak("hello")

        assertEquals(emptyList<String>(), fallback.spoken)
    }

    @Test
    fun `fails only if both the primary and the fallback fail`() = runTest {
        val primary = FakeTextToSpeech(succeeds = false)
        val fallback = FakeTextToSpeech(succeeds = false)
        val tts = FallbackTextToSpeech(primary, fallback)

        val result = tts.speak("hello")

        assertFalse(result)
    }
}
