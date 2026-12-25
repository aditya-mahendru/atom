package com.atom.app.speech

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FRAME_SIZE = 1_600 // 100ms @ 16kHz

class CommandRecorderTest {
    private fun loudFrame() = ShortArray(FRAME_SIZE) { 20_000 }
    private fun quietFrame() = ShortArray(FRAME_SIZE) { 0 }

    @Test
    fun `stops after a run of silence following speech`() = runTest {
        val recorder = CommandRecorder(silenceRmsThreshold = 300.0, silenceDurationMs = 300, maxDurationMs = 10_000)
        // speech, speech, 300ms of silence (3 frames), then speech again - should stop right
        // after the silence, never consuming that trailing speech frame.
        val fed = listOf(loudFrame(), loudFrame(), quietFrame(), quietFrame(), quietFrame(), loudFrame())

        val recorded = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(5 * FRAME_SIZE, recorded.samples.size)
        assertTrue(recorded.hasSpoken)
    }

    @Test
    fun `stops at the safety cap even without silence`() = runTest {
        val recorder = CommandRecorder(silenceRmsThreshold = 300.0, silenceDurationMs = 10_000, maxDurationMs = 500)
        val fed = List(20) { loudFrame() }

        val recorded = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(5 * FRAME_SIZE, recorded.samples.size) // 500ms / 100ms-per-frame
        assertTrue(recorded.hasSpoken)
    }

    @Test
    fun `immediate silence (wake word then nothing) captures only that silence`() = runTest {
        val recorder = CommandRecorder(
            silenceRmsThreshold = 300.0,
            silenceDurationMs = 300,
            leadingSilenceTimeoutMs = 300,
            maxDurationMs = 10_000,
        )
        val fed = List(10) { quietFrame() }

        val recorded = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(3 * FRAME_SIZE, recorded.samples.size)
        assertFalse(recorded.hasSpoken)
    }

    @Test
    fun `a natural pause before the user starts speaking isn't mistaken for them being done`() = runTest {
        val recorder = CommandRecorder(
            silenceRmsThreshold = 300.0,
            silenceDurationMs = 300,
            leadingSilenceTimeoutMs = 1_000,
            maxDurationMs = 10_000,
        )
        // 500ms of silence right after the wake word (normal - well under leadingSilenceTimeoutMs,
        // but already past the much shorter silenceDurationMs that would apply once they've
        // actually started talking) must not end the recording before they say anything.
        val fed = List(5) { quietFrame() } + listOf(loudFrame(), loudFrame()) + List(3) { quietFrame() }

        val recorded = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(10 * FRAME_SIZE, recorded.samples.size) // every frame: trailing silence stops 300ms after speech, i.e. right at the end
        assertTrue(recorded.hasSpoken)
    }

    @Test
    fun `a brief blip shorter than the onset window isn't mistaken for the user starting to speak`() = runTest {
        val recorder = CommandRecorder(
            silenceRmsThreshold = 300.0,
            silenceDurationMs = 300,
            leadingSilenceTimeoutMs = 1_000,
            maxDurationMs = 10_000,
            minSpeechOnsetMs = 250,
        )
        // A single 100ms loud frame (e.g. a chime echo AEC hasn't fully cancelled) is shorter than
        // the 250ms onset window, so it must not flip hasSpoken - recording should keep waiting
        // through it under leadingSilenceTimeoutMs, not end as if the user had spoken and gone
        // silent again.
        val fed = listOf(quietFrame(), loudFrame()) + List(10) { quietFrame() }

        val recorded = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertFalse(recorded.hasSpoken)
    }

    @Test
    fun `sustained loudness past the onset window does confirm the user started speaking`() = runTest {
        val recorder = CommandRecorder(
            silenceRmsThreshold = 300.0,
            silenceDurationMs = 300,
            leadingSilenceTimeoutMs = 1_000,
            maxDurationMs = 10_000,
            minSpeechOnsetMs = 250,
        )
        // Three consecutive loud frames (300ms) clear the 250ms onset window, unlike the single
        // blip above - genuine speech should still be recognized promptly.
        val fed = listOf(loudFrame(), loudFrame(), loudFrame()) + List(3) { quietFrame() }

        val recorded = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertTrue(recorded.hasSpoken)
    }

    @Test
    fun `leading silence past its own timeout still gives up, even if speech never starts`() = runTest {
        val recorder = CommandRecorder(
            silenceRmsThreshold = 300.0,
            silenceDurationMs = 10_000,
            leadingSilenceTimeoutMs = 300,
            maxDurationMs = 10_000,
        )
        val fed = List(10) { quietFrame() }

        val recorded = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(3 * FRAME_SIZE, recorded.samples.size) // a false-positive wake word doesn't pin listening for 10s
        assertFalse(recorded.hasSpoken)
    }
}
