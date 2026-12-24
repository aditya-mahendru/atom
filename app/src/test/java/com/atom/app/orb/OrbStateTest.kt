package com.atom.app.orb

import com.atom.app.audio.TalkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun stepped(state: OrbState, steps: Int, talk: TalkState = TalkState.OFF, musicPlaying: Boolean = false, muted: Boolean = false, micLevel: Float = 0f, dt: Float = 1f / 30f) {
    repeat(steps) {
        state.update(dt, talk, musicPlaying, muted, micLevel, slotCenterX = 100f, slotCenterY = 100f, slotRadius = 50f)
    }
}

class OrbStateTest {
    @Test
    fun `form rises while listening and falls back to zero once off`() {
        val state = OrbState()
        stepped(state, steps = 120, talk = TalkState.LISTENING)
        assertTrue("expected form near 1 while listening, was ${state.form}", state.form > 0.9f)

        stepped(state, steps = 120, talk = TalkState.OFF)
        assertTrue("expected form near 0 once off, was ${state.form}", state.form < 0.1f)
    }

    @Test
    fun `form rises while music plays even with no talk`() {
        val state = OrbState()
        stepped(state, steps = 120, musicPlaying = true)
        assertTrue("expected form near 1 while music plays, was ${state.form}", state.form > 0.9f)
    }

    @Test
    fun `green rises while music plays without talk, and falls while talking`() {
        val state = OrbState()
        stepped(state, steps = 300, musicPlaying = true)
        assertTrue("expected green near 1, was ${state.green}", state.green > 0.9f)

        stepped(state, steps = 300, musicPlaying = true, talk = TalkState.LISTENING)
        assertTrue("expected green near 0 while talking over music, was ${state.green}", state.green < 0.1f)
    }

    @Test
    fun `thinking swirl is clearly faster than listening or idle swirl`() {
        val thinking = OrbState().apply { stepped(this, steps = 120, talk = TalkState.THINKING) }
        val listening = OrbState().apply { stepped(this, steps = 120, talk = TalkState.LISTENING) }
        val idle = OrbState().apply { stepped(this, steps = 120) }

        assertTrue(
            "thinking swirl ${thinking.swirl} should be far above listening swirl ${listening.swirl}",
            thinking.swirl > listening.swirl * 2,
        )
        assertTrue(
            "thinking swirl ${thinking.swirl} should be far above idle swirl ${idle.swirl}",
            thinking.swirl > idle.swirl * 2,
        )
    }

    @Test
    fun `listening and speaking level follow real mic level, thinking does not`() {
        val listening = OrbState().apply { stepped(this, steps = 120, talk = TalkState.LISTENING, micLevel = 0.9f) }
        assertTrue("expected listening level to follow mic level, was ${listening.level}", listening.level > 0.8f)

        val speaking = OrbState().apply { stepped(this, steps = 120, talk = TalkState.SPEAKING, micLevel = 0.9f) }
        assertTrue("expected speaking level to follow mic level, was ${speaking.level}", speaking.level > 0.8f)

        val thinking = OrbState().apply { stepped(this, steps = 120, talk = TalkState.THINKING, micLevel = 0.9f) }
        assertTrue("expected thinking level to ignore mic level, was ${thinking.level}", thinking.level < 0.5f)
    }

    @Test
    fun `muted dims toward one and slows speed`() {
        val unmuted = OrbState().apply { stepped(this, steps = 120, musicPlaying = true) }
        val muted = OrbState().apply { stepped(this, steps = 120, musicPlaying = true, muted = true) }

        assertTrue("expected mute near 1, was ${muted.mute}", muted.mute > 0.9f)
        assertTrue("expected muted speed ${muted.speed} below unmuted speed ${unmuted.speed}", muted.speed < unmuted.speed)
    }

    @Test
    fun `time and phase stay bounded over many simulated days, never freezing`() {
        val state = OrbState()
        // Large dt per step to cover ~20 simulated days in a handful of calls rather than
        // millions of real-sized ones - update()'s own math (ease/sin/mod) is bounded regardless
        // of dt size, so this is a valid stand-in for a long-running idle app.
        repeat(2_000) {
            state.update(dt = 864f, TalkState.OFF, musicPlaying = true, muted = false, micLevel = 0f, slotCenterX = 100f, slotCenterY = 100f, slotRadius = 50f)
        }
        assertTrue("expected time to stay wrapped, was ${state.time}", state.time in 0f..OrbState.TIME_WRAP_SECONDS)
        assertTrue("expected phase to stay wrapped, was ${state.phase}", state.phase in 0f..OrbState.TIME_WRAP_SECONDS)

        val before = state.time
        stepped(state, steps = 30)
        assertTrue("expected time to keep advancing past a wrap, was $before then ${state.time}", state.time != before)
    }

    @Test
    fun `position eases toward the slot and snaps on the very first update`() {
        val state = OrbState()
        state.update(1f / 30f, TalkState.OFF, musicPlaying = false, muted = false, micLevel = 0f, slotCenterX = 200f, slotCenterY = 300f, slotRadius = 40f)
        assertEquals(200f, state.x, 0.001f)
        assertEquals(300f, state.y, 0.001f)
        assertEquals(40f, state.r, 0.001f)

        stepped(state, steps = 60)
        assertTrue("expected x to ease toward 100, was ${state.x}", state.x in 95f..105f)
    }
}
