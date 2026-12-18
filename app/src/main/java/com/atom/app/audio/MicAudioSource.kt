package com.atom.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Captures from the device microphone via [AudioRecord]. Requires RECORD_AUDIO to already be
 * granted; the system throws from `AudioRecord`'s constructor otherwise, which callers should
 * let propagate rather than catch silently, since a missing permission is a caller bug.
 */
class MicAudioSource : AudioSource {
    @SuppressLint("MissingPermission")
    override fun frames(): Flow<ShortArray> = callbackFlow {
        val minBufferSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minBufferSize > 0) { "Device doesn't support ${SAMPLE_RATE_HZ}Hz mono PCM16 capture" }

        val bufferSize = minBufferSize * 2
        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            error("AudioRecord failed to initialize")
        }
        try {
            audioRecord.startRecording()
        } catch (e: Exception) {
            audioRecord.release()
            throw e
        }

        // AudioRecord.read is blocking I/O, not coroutine-aware, so it runs on its own child
        // coroutine; awaitClose below is what actually stops it and frees the mic.
        val readerJob = launch(Dispatchers.IO) {
            val buffer = ShortArray(bufferSize / 2)
            while (isActive) {
                val read = audioRecord.read(buffer, 0, buffer.size)
                if (read > 0) {
                    trySend(buffer.copyOf(read))
                } else if (read < 0) {
                    close(IllegalStateException("AudioRecord.read failed with error code $read"))
                    break
                }
            }
        }

        awaitClose {
            readerJob.cancel()
            audioRecord.stop()
            audioRecord.release()
        }
    }
}
