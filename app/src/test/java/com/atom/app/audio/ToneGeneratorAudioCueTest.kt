package com.atom.app.audio

import android.media.ToneGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTone : Tone {
    val startedTones = mutableListOf<Pair<Int, Int>>()
    var released = false

    override fun startTone(type: Int, durationMs: Int) {
        startedTones.add(type to durationMs)
    }

    override fun release() {
        released = true
    }
}

class ToneGeneratorAudioCueTest {
    @Test
    fun `heard and done play distinguishable tones`() {
        val tone = FakeTone()
        val cue = ToneGeneratorAudioCue { tone }

        cue.heard()
        cue.done()

        assertEquals(listOf(ToneGenerator.TONE_PROP_BEEP, ToneGenerator.TONE_PROP_BEEP2), tone.startedTones.map { it.first })
    }

    @Test
    fun `release releases the underlying tone`() {
        val tone = FakeTone()

        ToneGeneratorAudioCue { tone }.release()

        assertTrue(tone.released)
    }

    @Test
    fun `a construction failure disables cues instead of crashing the caller`() {
        val cue = ToneGeneratorAudioCue { throw RuntimeException("no free tone generators") }

        cue.heard()
        cue.done()
        cue.release()
    }
}
