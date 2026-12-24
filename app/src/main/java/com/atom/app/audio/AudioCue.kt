package com.atom.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val CUE_SAMPLE_RATE_HZ = 44_100
private const val NOTE_DURATION_MS = 90
private const val ATTACK_MS = 8.0
private val RISING_NOTES_HZ = listOf(660.0, 880.0)
private val FALLING_NOTES_HZ = listOf(880.0, 660.0)

/** Short audio cues so the user knows Atom heard the wake word, and when it's done speaking. */
interface AudioCue {
    fun heard()
    fun done()
    fun release()
}

/** Thin seam over [AudioTrack] so [ChimeAudioCue]'s own logic - not just its wiring - can be
 *  unit-tested without the real Android audio framework. */
internal interface Chime {
    fun play()
    fun release()
}

private class RealChime(samples: ShortArray) : Chime {
    private val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(CUE_SAMPLE_RATE_HZ)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setBufferSizeInBytes(samples.size * 2)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()
        .apply { write(samples, 0, samples.size) }

    override fun play() {
        // MODE_STATIC doesn't rewind on its own once a previous play() has run to the end, and
        // setPlaybackHeadPosition only takes effect while stopped - both calls are needed to
        // reliably replay the same short buffer from the start every time.
        track.stop()
        track.setPlaybackHeadPosition(0)
        track.play()
    }

    override fun release() = track.release()
}

/**
 * A soft, two-note sine chime rather than a harsher tone-generator-style beep: "heard" rises (low
 * note then high), "done" falls (high then low) - distinguishable, and each note has a quick
 * attack with an exponential decay (a bell-like envelope) rather than an abrupt on/off, which is
 * what made an earlier ToneGenerator-based version of this sound harsh.
 *
 * Building the underlying player can throw (e.g. no audio output available) - a failure here
 * shouldn't take down the whole wake-word pipeline, just silently mean no cues. Must be [release]d
 * once done (by the caller, in its own cleanup path) - it otherwise leaks a native resource for as
 * long as the process lives.
 */
class ChimeAudioCue internal constructor(
    createHeardChime: () -> Chime,
    createDoneChime: () -> Chime,
) : AudioCue {
    constructor() : this(
        createHeardChime = { RealChime(chimeSamples(RISING_NOTES_HZ)) },
        createDoneChime = { RealChime(chimeSamples(FALLING_NOTES_HZ)) },
    )

    private val heardChime = safeCreate(createHeardChime)
    private val doneChime = safeCreate(createDoneChime)

    override fun heard() {
        heardChime?.play()
    }

    override fun done() {
        doneChime?.play()
    }

    override fun release() {
        heardChime?.release()
        doneChime?.release()
    }

    private fun safeCreate(create: () -> Chime): Chime? = try {
        create()
    } catch (e: RuntimeException) {
        Log.e("AudioCue", "Failed to initialize audio cue chime - cues disabled", e)
        null
    }
}

/** Pure PCM generation - no Android dependency - so the envelope shape itself is unit-testable. */
internal fun chimeSamples(notesHz: List<Double>, noteDurationMs: Int = NOTE_DURATION_MS): ShortArray =
    notesHz.flatMap { freq -> sineNote(freq, noteDurationMs).toList() }.toShortArray()

private fun sineNote(freqHz: Double, durationMs: Int, amplitude: Double = 0.5): ShortArray {
    val sampleCount = CUE_SAMPLE_RATE_HZ * durationMs / 1_000
    val attackSamples = (CUE_SAMPLE_RATE_HZ * ATTACK_MS / 1_000).toInt().coerceAtLeast(1)
    // Decays to roughly 2% of the peak by the note's end - audibly soft, not an abrupt cutoff.
    val decayRate = 4.0 / sampleCount
    return ShortArray(sampleCount) { i ->
        val attack = (i.toDouble() / attackSamples).coerceAtMost(1.0)
        val decay = exp(-decayRate * i)
        val envelope = attack * decay
        (amplitude * envelope * Short.MAX_VALUE * sin(2 * PI * freqHz * i / CUE_SAMPLE_RATE_HZ)).toInt().toShort()
    }
}
