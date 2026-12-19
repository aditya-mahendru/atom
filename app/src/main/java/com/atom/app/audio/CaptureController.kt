package com.atom.app.audio

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
    // isMuted and isCapturing used to be two separate fields (a Job? and a Boolean): a reader could
    // catch the moment between the two writes, seeing a torn, impossible combination (muted *and*
    // still capturing). An AtomicReference<State> fixes that, but a plain "read, then conditionally
    // write" (`if (state == X) state = Y`) is itself not atomic: another thread's write can land
    // between the read and the write, and get silently overwritten by one based on stale
    // information. That's exactly what could undo a mute(): start()'s completion handler reads
    // `state` (still the old Capturing), then mute() runs entirely (cancel + write Muted), then the
    // handler's own write finally happens and clobbers Muted back to Idle - re-enabling the mic
    // right after the user muted it. compareAndSet/getAndSet make the read-and-write one atomic
    // step, so a write can never be based on information that's already stale.
    private sealed interface State {
        data object Idle : State
        data class Capturing(val job: Job) : State
        data object Muted : State
    }

    private val state = AtomicReference<State>(State.Idle)

    val isMuted: Boolean
        get() = state.get() is State.Muted

    val isCapturing: Boolean
        get() = (state.get() as? State.Capturing)?.job?.isActive == true

    fun start() {
        // CoroutineStart.LAZY: on the real scope (Dispatchers.Default), an eagerly-launched job
        // can start running - meaning actually open the mic and publish frames - on another
        // thread immediately, before this function even reaches the compareAndSet below. Starting
        // it only after the CAS succeeds means the real capture side effect can't happen at all
        // until we've confirmed the controller is actually meant to be capturing.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                audioSource.frames().collect { frame -> audioBus.publish(frame) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
            }
        }
        val captured = State.Capturing(job)
        if (!state.compareAndSet(State.Idle, captured)) {
            job.cancel()
            return
        }
        // The job can end on its own (the source failed, or its flow just completed) as well as
        // via mute()'s cancel(). Without this, a failure left `state` stuck as Capturing(deadJob)
        // forever: isCapturing correctly read false, but start()'s guard never let it restart.
        // compareAndSet only resets to Idle if state is still exactly this Capturing instance *at
        // the moment of the write* - it can't clobber a Muted that mute() already set, however the
        // two are interleaved.
        job.invokeOnCompletion { state.compareAndSet(captured, State.Idle) }
        job.start()
    }

    /** Cancels the frame collection - for a real [MicAudioSource] this releases the mic, not just stops forwarding. */
    fun mute() {
        // getAndSet: state becomes Muted and we learn the job to cancel in one atomic step, so
        // there's no window where state still reads Capturing after we've decided to mute.
        (state.getAndSet(State.Muted) as? State.Capturing)?.job?.cancel()
    }

    fun unmute() {
        if (!state.compareAndSet(State.Muted, State.Idle)) return
        start()
    }

    fun toggleMute() {
        if (isMuted) unmute() else mute()
    }
}
