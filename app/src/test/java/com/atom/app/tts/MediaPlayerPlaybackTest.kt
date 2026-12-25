package com.atom.app.tts

import java.io.File
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [playMp3] itself is Android-framework-dependent (a real `MediaPlayer` - see its own docstring
 * and CLAUDE.md's coverage-exclusion list), so it isn't JVM-unit-testable end to end.
 * [cleanupIfCancelled] is the plain, Android-free piece extracted from it that decides whether to
 * run cleanup during the two mid-function cancellation re-checks that previously leaked a temp
 * file (they called `releasePlayer()` but not `file.delete()`). These tests exercise that exact
 * decision against a real file on disk, not a fake standing in for one.
 */
class MediaPlayerPlaybackTest {
    @Test
    fun `cleanupIfCancelled deletes the temp file once the continuation is cancelled`() = runTest {
        lateinit var cont: CancellableContinuation<Unit>
        val job = launch { suspendCancellableCoroutine<Unit> { cont = it } }
        testScheduler.advanceUntilIdle()

        val file = File.createTempFile("atom_tts_test_", ".mp3")
        assertTrue(file.exists())

        job.cancel()
        testScheduler.advanceUntilIdle()

        val bailedOut = cleanupIfCancelled(cont) { file.delete() }

        assertTrue("cleanupIfCancelled should report the caller must bail out", bailedOut)
        assertFalse("the temp file should have been deleted", file.exists())
    }

    @Test
    fun `cleanupIfCancelled leaves the temp file alone while still active`() = runTest {
        lateinit var cont: CancellableContinuation<Unit>
        val job = launch { suspendCancellableCoroutine<Unit> { cont = it } }
        testScheduler.advanceUntilIdle()

        val file = File.createTempFile("atom_tts_test_", ".mp3")
        assertTrue(file.exists())

        val bailedOut = cleanupIfCancelled(cont) { file.delete() }

        assertFalse("an active continuation shouldn't trigger cleanup", bailedOut)
        assertTrue("the temp file should be untouched", file.exists())

        job.cancel()
        file.delete()
    }
}
