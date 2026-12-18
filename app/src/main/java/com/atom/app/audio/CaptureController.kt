package com.atom.app.audio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Orchestrates capture start/stop/mute. Plain Kotlin, no Android framework dependency, so it's
 * unit-testable against a fake source (in `src/test`) - the service that owns one is the thin,
 * untestable shell.
 */
class CaptureController(
    private val audioSource: AudioSource,
    private val audioBus: AudioFrameBus,
    private val scope: CoroutineScope,
    private val onError: (Throwable) -> Unit = {},
) {
    private var job: Job? = null

    var isMuted: Boolean = false
        private set

    // Checking liveness, not just non-null, means a completed/failed job never needs to be
    // nulled out from inside the coroutine itself: that self-clearing from another thread is
    // what let a mute-then-unmute race wipe out a newer job (or a job that failed instantly
    // beat the `job = scope.launch {...}` assignment and got nulled right after being set).
    val isCapturing: Boolean
        get() = job?.isActive == true

    fun start() {
        if (isMuted || isCapturing) return
        job = scope.launch {
            try {
                audioSource.frames().collect { frame -> audioBus.publish(frame) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
            }
        }
    }

    /** Cancels the frame collection - for a real [MicAudioSource] this releases the mic, not just stops forwarding. */
    fun mute() {
        isMuted = true
        job?.cancel()
        job = null
    }

    fun unmute() {
        isMuted = false
        start()
    }

    fun toggleMute() {
        if (isMuted) unmute() else mute()
    }
}
