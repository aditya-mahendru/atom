package com.atom.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private class FakeChime : Chime {
    var playCount = 0
    var released = false

    override fun play() {
        playCount++
    }

    override fun release() {
        released = true
    }
}

class ChimeAudioCueTest {
    @Test
    fun `heard and done play their own distinct chime`() {
        val heardChime = FakeChime()
        val doneChime = FakeChime()
        val cue = ChimeAudioCue({ heardChime }, { doneChime })

        cue.heard()

        assertEquals(1, heardChime.playCount)
        assertEquals(0, doneChime.playCount)

        cue.done()

        assertEquals(1, heardChime.playCount)
        assertEquals(1, doneChime.playCount)
    }

    @Test
    fun `release releases both chimes`() {
        val heardChime = FakeChime()
        val doneChime = FakeChime()

        ChimeAudioCue({ heardChime }, { doneChime }).release()

        assertTrue(heardChime.released)
        assertTrue(doneChime.released)
    }

    @Test
    fun `a construction failure disables cues instead of crashing the caller`() {
        val cue = ChimeAudioCue({ throw RuntimeException("no audio output") }, { throw RuntimeException("no audio output") })

        cue.heard()
        cue.done()
        cue.release()
    }

    @Test
    fun `generated samples start near silence and decay toward the end, not an abrupt cutoff`() {
        val samples = chimeSamples(notesHz = listOf(660.0), noteDurationMs = 90)

        val peak = samples.maxOf { abs(it.toInt()) }
        assertTrue("first sample should be near zero (attack ramp), was ${samples.first()}", abs(samples.first().toInt()) < peak / 10)
        assertTrue("last sample should be well below peak (decay), was ${samples.last()} vs peak $peak", abs(samples.last().toInt()) < peak / 10)
        assertTrue("should reach a clearly audible peak", peak > Short.MAX_VALUE / 10)
    }

    @Test
    fun `rising and falling chimes are each two notes long`() {
        val oneNote = chimeSamples(notesHz = listOf(660.0), noteDurationMs = 90)
        val twoNotes = chimeSamples(notesHz = listOf(660.0, 880.0), noteDurationMs = 90)

        assertEquals(oneNote.size * 2, twoNotes.size)
    }
}
