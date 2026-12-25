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
    // Separate, longer allowance for silence before the user has said anything at all: a brief
    // pause right after the wake word (finishing the thought, or just the natural beat after "Hey
    // Atom") is completely normal and easily exceeds silenceDurationMs - without this, recording
    // would end (as near-total silence) before the user even started their real command, which
    // looks to them like listening never really started. Longer than silenceDurationMs, but still
    // bounded, so a false-positive wake-word trigger (nobody actually spoke) doesn't pin the mic
    // in a "listening" state for the full maxDurationMs every time.
    private val leadingSilenceTimeoutMs: Long = 3_000,
    // Public: a clip at this length means recording hit the cap without ever seeing silence,
    // which callers that loop unbounded (listening for "stop" without a wake word between
    // ringing announcements) need to tell apart from a genuine, brief utterance.
    val maxDurationMs: Long = 15_000,
    // A single loud frame flipping hasSpoken immediately was too easy to trigger on a brief
    // transient that isn't the user talking - in particular, an "heard"/"done" chime's own echo
    // that AEC hasn't fully cancelled yet. Real speech sustains above the RMS threshold for far
    // longer than one frame, so requiring this much *continuous* loudness before confirming
    // hasSpoken filters the blip out without dropping any audio (every frame is still collected
    // either way - this only delays when the shorter trailing-silence timeout kicks in).
    private val minSpeechOnsetMs: Long = 150,
) {
    suspend fun recordUntilSilence(frames: Flow<ShortArray>): RecordedCommand {
        val samples = mutableListOf<Short>()
        var silentMs = 0L
        var totalMs = 0L
        var consecutiveLoudMs = 0L
        var hasSpoken = false

        frames.takeWhile { frame ->
            for (s in frame) samples.add(s)
            val frameMs = frame.size * 1_000L / SAMPLE_RATE_HZ
            totalMs += frameMs
            val loud = rms(frame) >= silenceRmsThreshold
            consecutiveLoudMs = if (loud) consecutiveLoudMs + frameMs else 0L
            if (consecutiveLoudMs >= minSpeechOnsetMs) hasSpoken = true
            silentMs = if (loud) 0L else silentMs + frameMs
            val silenceTimeout = if (hasSpoken) silenceDurationMs else leadingSilenceTimeoutMs
            silentMs < silenceTimeout && totalMs < maxDurationMs
        }.collect {}

        return RecordedCommand(samples.toShortArray(), hasSpoken)
    }

    /** No custom equals/hashCode: [samples] is only ever read once per recording, never compared. */
    class RecordedCommand(val samples: ShortArray, val hasSpoken: Boolean)

    private fun rms(frame: ShortArray): Double {
        if (frame.isEmpty()) return 0.0
        var sumSquares = 0.0
        for (s in frame) sumSquares += s.toDouble() * s.toDouble()
        return sqrt(sumSquares / frame.size)
    }
}
