package com.atom.app.tts

import android.media.MediaPlayer
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private const val TAG = "AtomTTS"

/**
 * Writes raw [bytes] (MP3, from [OpenAiTextToSpeech]) to a temp file under [cacheDir] and plays it
 * via Android's [MediaPlayer], suspending until playback finishes. `MediaPlayer` has no in-memory
 * playback API - it needs a file path or descriptor. Android-framework dependent, so this isn't
 * unit-testable in a plain JVM test (see CLAUDE.md's coverage-exclusion list).
 */
suspend fun playMp3(bytes: ByteArray, cacheDir: File): Boolean = suspendCancellableCoroutine { cont ->
    val file = File.createTempFile("atom_tts_", ".mp3", cacheDir)
    var player: MediaPlayer? = null
    // The completion/error listeners and a cancellation can each try to release the same player -
    // release() isn't documented as safe to call concurrently from two paths, so this makes "who
    // actually releases it" a single atomic decision instead of a race.
    val released = AtomicBoolean(false)

    fun releasePlayer() {
        if (released.compareAndSet(false, true)) player?.release()
    }

    fun finish(result: Boolean) {
        releasePlayer()
        file.delete()
        if (cont.isActive) cont.resume(result)
    }

    cont.invokeOnCancellation {
        // stop() throws if called before prepare() completes or after release() - either way,
        // the player is already not playing, so the failure is safe to ignore.
        try {
            player?.stop()
        } catch (e: Exception) {
            // Already stopped/not yet prepared - releasePlayer() below still runs regardless.
        }
        releasePlayer()
        file.delete()
    }

    // If the coroutine is already cancelled by the time invokeOnCancellation was registered
    // above, its handler already ran synchronously - but `player` was still null then, so it
    // released nothing. Without this check, execution falls straight through into creating (and
    // playing!) a MediaPlayer anyway, after cancellation was already requested.
    if (!cont.isActive) return@suspendCancellableCoroutine

    try {
        file.writeBytes(bytes)
        val mp = MediaPlayer()
        player = mp
        // Cancellation can land on another thread at any point in this synchronous block - these
        // re-checks (after `player` is assigned, and again after the potentially slow prepare())
        // catch it landing in the two biggest remaining windows instead of only at entry.
        if (!cont.isActive) {
            releasePlayer()
            return@suspendCancellableCoroutine
        }
        mp.setDataSource(file.absolutePath)
        mp.setOnCompletionListener { finish(true) }
        mp.setOnErrorListener { _, _, _ -> finish(false); true }
        mp.prepare()
        if (!cont.isActive) {
            releasePlayer()
            return@suspendCancellableCoroutine
        }
        Log.i(TAG, "Playback started")
        mp.start()
    } catch (e: Exception) {
        finish(false)
    }
}
