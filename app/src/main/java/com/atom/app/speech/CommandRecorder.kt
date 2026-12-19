package com.atom.app.speech

import com.atom.app.audio.SAMPLE_RATE_HZ
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.takeWhile

/**
 * Records audio frames until the user stops speaking (a run of silence), or a safety cap is hit.
 * Uses a simple RMS-energy threshold rather than a dedicated VAD model: simpler, and this project
 * already has one ONNX model (story 3's wake word) - no need for a second just for endpointing.
 */
class CommandRecorder(
    private val silenceRmsThreshold: Double = 300.0,
    private val silenceDurationMs: Long = 1_200,
    // Public: a clip at this length means recording hit the cap without ever seeing silence,
    // which callers that loop unbounded (listening for "stop" without a wake word between
    // ringing announcements) need to tell apart from a genuine, brief utterance.
    val maxDurationMs: Long = 15_000,
) {
    suspend fun recordUntilSilence(frames: Flow<ShortArray>): ShortArray {
        val samples = mutableListOf<Short>()
        var silentMs = 0L
        var totalMs = 0L

        frames.takeWhile { frame ->
            for (s in frame) samples.add(s)
            val frameMs = frame.size * 1_000L / SAMPLE_RATE_HZ
            totalMs += frameMs
            silentMs = if (rms(frame) < silenceRmsThreshold) silentMs + frameMs else 0L
            silentMs < silenceDurationMs && totalMs < maxDurationMs
        }.collect {}

        return samples.toShortArray()
    }

    private fun rms(frame: ShortArray): Double {
        if (frame.isEmpty()) return 0.0
        var sumSquares = 0.0
        for (s in frame) sumSquares += s.toDouble() * s.toDouble()
        return sqrt(sumSquares / frame.size)
    }
}
