package com.atom.app.audio

import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A normalized (0..1) running microphone level for the particle orb (story #17) to react to -
 * a second, passive collector on [AtomAudioBus.frames] (see that interface's own doc on why more
 * than one collector is fine), so the orb doesn't need to couple to [CaptureController] or
 * [CaptureService] internals. Collects for the whole app process lifetime once touched, the same
 * "always-on infrastructure" shape as [AtomAudioBus] itself - there's nothing to start/stop since
 * a [kotlinx.coroutines.flow.SharedFlow] with no publisher just never emits.
 */
object AtomMicLevel {
    // A normal speaking voice peaks well below Short's range; CommandRecorder's own silence
    // threshold (300.0) calibrates the quiet end, this calibrates a roughly "comfortably loud"
    // ceiling the same informal way - exact tuning happens visually during the live device test.
    internal const val NORMALIZATION_REFERENCE = 3_000.0

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            AtomAudioBus.frames.collect { frame -> _level.value = normalizedRms(frame) }
        }
    }

    internal fun normalizedRms(frame: ShortArray): Float {
        if (frame.isEmpty()) return 0f
        var sumSquares = 0.0
        for (sample in frame) sumSquares += sample.toDouble() * sample.toDouble()
        val rms = sqrt(sumSquares / frame.size)
        return (rms / NORMALIZATION_REFERENCE).toFloat().coerceIn(0f, 1f)
    }
}
