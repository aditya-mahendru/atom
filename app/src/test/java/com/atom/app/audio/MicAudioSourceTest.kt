package com.atom.app.audio

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [MicAudioSource] itself constructs a real `AudioRecord` directly, so it isn't JVM-unit-testable
 * (see CLAUDE.md's coverage-exclusion list) - the actual hazard this guards against (a real reader
 * thread genuinely mid-`audioRecord.read()`, a blocking native call) isn't something a plain unit
 * test can reproduce either. What *is* unit-testable, and what's tested here, is the ordering
 * contract [stopCapture] exists to guarantee: teardown never runs until the reader job has
 * actually finished, not merely been asked to cancel. This is a call-order test, not a true
 * concurrency/race reproduction.
 */
class MicAudioSourceTest {
    @Test
    fun `stopCapture waits for the reader job to actually finish before tearing down`() = runTest {
        val events = mutableListOf<String>()
        val readerJob = launch {
            try {
                events.add("reader-started")
                awaitCancellation()
            } finally {
                // Stands in for the reader coroutine's blocking audioRecord.read() call finally
                // returning and the loop noticing cancellation - the exact moment after which it's
                // safe to release the AudioRecord.
                events.add("reader-exited")
            }
        }
        testScheduler.advanceUntilIdle()

        stopCapture(readerJob) { events.add("teardown") }

        assertEquals(listOf("reader-started", "reader-exited", "teardown"), events)
    }

    @Test
    fun `stopCapture still runs teardown when the reader job has already finished`() = runTest {
        val events = mutableListOf<String>()
        val readerJob = launch { events.add("reader-ran") }
        testScheduler.advanceUntilIdle()

        stopCapture(readerJob) { events.add("teardown") }

        assertEquals(listOf("reader-ran", "teardown"), events)
    }

    @Test
    fun `stopCapture still runs teardown if the reader job never exits, bounded by the timeout`() = runTest {
        val events = mutableListOf<String>()
        val readerJob = launch {
            // Stands in for a reader wedged well past any reasonable wait - cancellation is
            // requested but (deliberately, for this test only) never actually takes effect.
            withContext(NonCancellable) { delay(READER_JOIN_TIMEOUT_MS * 10) }
            events.add("reader-eventually-exited")
        }
        testScheduler.runCurrent() // let it start and reach the NonCancellable delay, without skipping past it

        stopCapture(readerJob) { events.add("teardown") }

        // teardown ran despite the reader not having exited yet - the bounded timeout, not an
        // indefinite wait, is what let this call return at all.
        assertEquals(listOf("teardown"), events)
        readerJob.cancel()
    }
}
