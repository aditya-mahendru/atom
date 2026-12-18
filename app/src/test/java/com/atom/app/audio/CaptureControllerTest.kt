@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.atom.app.audio

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureControllerTest {
    @Test
    fun `start publishes frames from the source to the bus`() = runTest {
        val source = FakeAudioSource(framesToEmit = listOf(shortArrayOf(1, 2), shortArrayOf(3, 4)))
        val bus = AudioFrameBusImpl()
        val received = mutableListOf<ShortArray>()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val collectJob = scope.launch { bus.frames.collect { received.add(it) } }

        val controller = CaptureController(source, bus, scope)
        controller.start()
        advanceUntilIdle()

        assertEquals(2, received.size)
        assertEquals(1, source.startCount)
        collectJob.cancel()
    }

    @Test
    fun `mute stops the underlying source, not just forwarding`() = runTest {
        val source = FakeAudioSource(framesToEmit = listOf(shortArrayOf(1)), frameIntervalMs = 1000)
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))

        val controller = CaptureController(source, bus, scope)
        controller.start()
        advanceUntilIdle()

        controller.mute()
        advanceUntilIdle()

        assertTrue(controller.isMuted)
        assertFalse(controller.isCapturing)
        assertEquals(1, source.stopCount)
    }

    @Test
    fun `unmute resumes capture`() = runTest {
        val source = FakeAudioSource(framesToEmit = listOf(shortArrayOf(1)))
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))

        val controller = CaptureController(source, bus, scope)
        controller.start()
        advanceUntilIdle()
        controller.mute()
        advanceUntilIdle()

        controller.unmute()
        advanceUntilIdle()

        assertFalse(controller.isMuted)
        assertEquals(2, source.startCount)
    }

    @Test
    fun `mute then quick unmute doesn't let the old job's cleanup clobber the new one`() = runTest {
        val source = FakeAudioSource(framesToEmit = listOf(shortArrayOf(1)), frameIntervalMs = 1000)
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val controller = CaptureController(source, bus, scope)

        controller.start()
        advanceUntilIdle()

        // Back-to-back, before the cancelled job's own cleanup has necessarily run: this is the
        // exact race a self-nulling `finally` inside the coroutine used to be vulnerable to.
        controller.mute()
        controller.unmute()
        advanceUntilIdle()

        assertFalse(controller.isMuted)
        assertTrue(controller.isCapturing)
        assertEquals(2, source.startCount)
    }

    @Test
    fun `a source that fails immediately reports the error and leaves isCapturing false`() = runTest {
        val source = FakeAudioSource(failImmediately = true)
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        var reportedError: Throwable? = null
        val controller = CaptureController(source, bus, scope, onError = { reportedError = it })

        controller.start()
        advanceUntilIdle()

        assertFalse(controller.isCapturing)
        assertEquals("fake audio source failure", reportedError?.message)
    }

    @Test
    fun `toggleMute flips between mute and unmute`() = runTest {
        val source = FakeAudioSource()
        val bus = AudioFrameBusImpl()
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val controller = CaptureController(source, bus, scope)

        controller.start()
        advanceUntilIdle()

        controller.toggleMute()
        advanceUntilIdle()
        assertTrue(controller.isMuted)

        controller.toggleMute()
        advanceUntilIdle()
        assertFalse(controller.isMuted)
    }
}
