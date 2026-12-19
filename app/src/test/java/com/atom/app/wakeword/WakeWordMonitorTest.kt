@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.atom.app.wakeword

import com.atom.app.audio.AudioFrameBusImpl
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordMonitorTest {
    @Test
    fun `fires once per utterance, not once per chunk above threshold`() = runTest {
        // A plateau above threshold (one utterance), a dip back below, then a second plateau
        // (a second utterance): exactly two detections, not five.
        val scorer = FakeAudioScorer(listOf(0.9f, 0.9f, 0.9f, 0.2f, 0.9f))
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val detections = mutableListOf<Unit>()

        val monitor = WakeWordMonitor(bus, scorer)
        val collectJob = scope.launch { monitor.detections.collect { detections.add(it) } }
        val runJob = scope.launch { monitor.run() }
        advanceUntilIdle()

        repeat(5) {
            scope.launch { bus.publish(shortArrayOf(0)) }
        }
        advanceUntilIdle()

        assertEquals(2, detections.size)
        collectJob.cancel()
        runJob.cancel()
    }

    @Test
    fun `a null score (not enough samples yet) never counts as a detection`() = runTest {
        val scorer = FakeAudioScorer(listOf(null, null, 0.9f))
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val detections = mutableListOf<Unit>()

        val monitor = WakeWordMonitor(bus, scorer)
        val collectJob = scope.launch { monitor.detections.collect { detections.add(it) } }
        val runJob = scope.launch { monitor.run() }
        advanceUntilIdle()

        repeat(3) {
            scope.launch { bus.publish(shortArrayOf(0)) }
        }
        advanceUntilIdle()

        assertEquals(1, detections.size)
        collectJob.cancel()
        runJob.cancel()
    }

    @Test
    fun `frames are never scored at all while suppressed, not just ignored`() = runTest {
        // Only one score is ever programmed: if a frame published while suppressed consumed it,
        // the later unsuppressed frame would see the scorer run dry (null) instead of 0.9f.
        val scorer = FakeAudioScorer(listOf(0.9f))
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val detections = mutableListOf<Unit>()

        val monitor = WakeWordMonitor(bus, scorer)
        monitor.suppressed = true
        val collectJob = scope.launch { monitor.detections.collect { detections.add(it) } }
        val runJob = scope.launch { monitor.run() }
        advanceUntilIdle()

        repeat(3) {
            scope.launch { bus.publish(shortArrayOf(0)) }
        }
        advanceUntilIdle()
        assertEquals(0, detections.size)

        monitor.suppressed = false
        scope.launch { bus.publish(shortArrayOf(0)) }
        advanceUntilIdle()

        assertEquals(1, detections.size)
        collectJob.cancel()
        runJob.cancel()
    }
}
