package com.atom.app.wakeword

import com.atom.app.audio.AudioFrameBus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Collects audio from an [AudioFrameBus] and runs it through a [WakeWordDetector], raising one
 * edge-triggered event per utterance on [detections] - not once per 80ms chunk for as long as the
 * score stays above threshold, which would otherwise fire repeatedly for a single "hey alexa".
 *
 * Nothing here needs to know about mute: the bus simply stops emitting frames while muted (see
 * CaptureController), so this naturally stops processing too.
 *
 * [run] is a plain suspend function rather than launching its own job, so the caller controls the
 * coroutine structure - needed so it can close the (native, non-interruptible) detector only once
 * [run] has actually returned, not merely once cancellation was requested.
 */
class WakeWordMonitor(
    private val audioBus: AudioFrameBus,
    private val detector: AudioScorer,
) {
    private val _detections = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val detections: SharedFlow<Unit> = _detections.asSharedFlow()

    private var armed = true

    suspend fun run() {
        audioBus.frames.collect { frame ->
            val score = detector.process(frame) ?: return@collect
            if (score >= detector.threshold) {
                if (armed) {
                    armed = false
                    _detections.emit(Unit)
                }
            } else {
                armed = true
            }
        }
    }
}
