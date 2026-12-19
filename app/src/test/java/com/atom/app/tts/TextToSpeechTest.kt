package com.atom.app.tts

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToSpeechTest {
    @Test
    fun `splits on sentence-ending punctuation`() {
        val sentences = splitIntoSentences("Turn on the lights. It's dark in here!  Done?")

        assertEquals(listOf("Turn on the lights.", "It's dark in here!", "Done?"), sentences)
    }

    @Test
    fun `a single sentence with no terminator is still one sentence`() {
        assertEquals(listOf("no punctuation here"), splitIntoSentences("no punctuation here"))
    }

    @Test
    fun `blank input produces no sentences`() {
        assertEquals(emptyList<String>(), splitIntoSentences("   "))
    }

    @Test
    fun `speakSentences speaks each sentence separately, in order`() = runTest {
        val tts = FakeTextToSpeech()

        tts.speakSentences("First sentence. Second sentence.")

        assertEquals(listOf("First sentence.", "Second sentence."), tts.spoken)
    }

    @Test
    fun `speakSentences succeeds only if every sentence did`() = runTest {
        val failing = FakeTextToSpeech(succeeds = false)

        val result = failing.speakSentences("One. Two.")

        assertFalse(result)
        assertEquals(2, failing.spoken.size)
    }

    @Test
    fun `speakSentences keeps going after a failed sentence instead of aborting the rest`() = runTest {
        var callCount = 0
        val tts = object : TextToSpeech {
            override suspend fun speak(text: String): Boolean {
                callCount++
                return callCount != 1
            }
        }

        val result = tts.speakSentences("First. Second.")

        assertFalse(result)
        assertEquals(2, callCount)
    }

    @Test
    fun `speakSentences succeeds when every sentence does`() = runTest {
        val tts = FakeTextToSpeech(succeeds = true)

        assertTrue(tts.speakSentences("All good. Still good."))
    }
}
