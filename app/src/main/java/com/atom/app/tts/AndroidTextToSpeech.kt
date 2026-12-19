package com.atom.app.tts

import android.content.Context
import android.speech.tts.UtteranceProgressListener
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import android.speech.tts.TextToSpeech as AndroidTtsEngine

/**
 * Wraps Android's built-in TTS engine as the on-device fallback for when the cloud call fails -
 * no network needed, but a noticeably more robotic voice. Android-framework dependent, so this
 * isn't unit-testable in a plain JVM test (see CLAUDE.md's coverage-exclusion list).
 */
class AndroidTextToSpeech(context: Context) : TextToSpeech {
    private val initialized = CompletableDeferred<Boolean>()
    private val engine: AndroidTtsEngine = AndroidTtsEngine(context.applicationContext) { status ->
        initialized.complete(status == AndroidTtsEngine.SUCCESS)
    }

    override suspend fun speak(text: String): Boolean {
        if (!initialized.await()) return false
        return suspendCancellableCoroutine { cont ->
            val utteranceId = UUID.randomUUID().toString()
            engine.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    // The deprecated no-error-code overload is abstract and must be implemented,
                    // but the system calls onError(String, Int) below on API 21+ (our minSdk is
                    // 26), which doesn't delegate to this one unless told to - so it's never
                    // actually invoked in practice.
                    @Suppress("OVERRIDE_DEPRECATION")
                    override fun onError(utteranceId: String?) = Unit

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
            )
            // Without this, cancelling the coroutine (e.g. the service being destroyed mid-reply)
            // leaves the engine still talking - nothing else ever tells it to stop.
            cont.invokeOnCancellation { engine.stop() }
            val result = engine.speak(text, AndroidTtsEngine.QUEUE_FLUSH, null, utteranceId)
            if (result == AndroidTtsEngine.ERROR && cont.isActive) cont.resume(false)
        }
    }

    /** Releases the engine's binding to the system TTS service - call once, when this instance
     * is no longer needed (e.g. the owning service's `onDestroy`). */
    fun shutdown() {
        engine.shutdown()
    }
}
