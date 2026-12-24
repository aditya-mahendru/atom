package com.atom.app.audio

import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log

private const val CUE_DURATION_MS = 150

/** Short audio cues so the user knows Atom heard the wake word, and when it's done speaking. */
interface AudioCue {
    fun heard()
    fun done()
    fun release()
}

/** Thin seam over [ToneGenerator] so [ToneGeneratorAudioCue]'s own logic - not just its
 *  wiring - can be unit-tested without the real Android media framework. */
internal interface Tone {
    fun startTone(type: Int, durationMs: Int)
    fun release()
}

private class RealTone(streamType: Int) : Tone {
    private val toneGenerator = ToneGenerator(streamType, ToneGenerator.MAX_VOLUME)
    override fun startTone(type: Int, durationMs: Int) {
        toneGenerator.startTone(type, durationMs)
    }
    override fun release() = toneGenerator.release()
}

/**
 * STREAM_MUSIC, matching the stream the rest of Atom's voice output plays on, so these cues
 * respect the same volume control the user already adjusts for Atom's voice.
 *
 * Constructing the underlying tone generator can throw (e.g. no free hardware tone-generator
 * slots on the device) - a failure here shouldn't take down the whole wake-word pipeline, just
 * silently mean no cues. Must be [release]d once done (by the caller, in its own cleanup path) -
 * it otherwise leaks a native resource for as long as the process lives.
 */
class ToneGeneratorAudioCue internal constructor(createTone: () -> Tone) : AudioCue {
    constructor() : this({ RealTone(AudioManager.STREAM_MUSIC) })

    private val tone: Tone? = try {
        createTone()
    } catch (e: RuntimeException) {
        Log.e("AudioCue", "Failed to initialize audio cue tone generator - cues disabled", e)
        null
    }

    override fun heard() {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, CUE_DURATION_MS)
    }

    override fun done() {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, CUE_DURATION_MS)
    }

    override fun release() {
        tone?.release()
    }
}
