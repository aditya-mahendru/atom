package com.atom.app.audio

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** A test double: emits canned frames and tracks how many times capture was started/stopped. */
class FakeAudioSource(
    private val framesToEmit: List<ShortArray> = listOf(shortArrayOf(1, 2, 3)),
    private val frameIntervalMs: Long = 0,
    private val failImmediately: Boolean = false,
) : AudioSource {
    var startCount = 0
        private set
    var stopCount = 0
        private set

    override fun frames(): Flow<ShortArray> = callbackFlow {
        startCount++
        if (failImmediately) {
            throw IllegalStateException("fake audio source failure")
        }
        for (frame in framesToEmit) {
            if (frameIntervalMs > 0) delay(frameIntervalMs)
            trySend(frame)
        }
        awaitClose { stopCount++ }
    }
}
