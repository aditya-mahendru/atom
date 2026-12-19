package com.atom.app.speech

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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

        val audio = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(5 * FRAME_SIZE, audio.size)
    }

    @Test
    fun `stops at the safety cap even without silence`() = runTest {
        val recorder = CommandRecorder(silenceRmsThreshold = 300.0, silenceDurationMs = 10_000, maxDurationMs = 500)
        val fed = List(20) { loudFrame() }

        val audio = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(5 * FRAME_SIZE, audio.size) // 500ms / 100ms-per-frame
    }

    @Test
    fun `immediate silence (wake word then nothing) captures only that silence`() = runTest {
        val recorder = CommandRecorder(silenceRmsThreshold = 300.0, silenceDurationMs = 300, maxDurationMs = 10_000)
        val fed = List(10) { quietFrame() }

        val audio = recorder.recordUntilSilence(flow { fed.forEach { emit(it) } })

        assertEquals(3 * FRAME_SIZE, audio.size)
    }
}
