package com.atom.app.wakeword

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioSystem
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs the real ONNX models against openwakeword's own public test clips (see
 * app/src/test/resources/wakeword), confirming the ported streaming algorithm actually detects
 * the wake word and doesn't false-positive on a different one - this is the "recorded positive
 * and negative clips run as automated tests" criterion. Uses the desktop onnxruntime artifact
 * (see app/build.gradle.kts), so no device or emulator is needed.
 */
class WakeWordDetectorTest {
    private fun newDetector() = WakeWordDetector(
        melspectrogramModel = File("src/main/assets/wakeword/melspectrogram.onnx").readBytes(),
        embeddingModel = File("src/main/assets/wakeword/embedding_model.onnx").readBytes(),
        wakeWordModel = File("src/main/assets/wakeword/alexa_v0.1.onnx").readBytes(),
    )

    private fun readPcm16Mono16k(path: String): ShortArray {
        AudioSystem.getAudioInputStream(File(path)).use { stream ->
            require(stream.format.sampleRate == 16000f) { "expected 16kHz, got ${stream.format.sampleRate}" }
            require(stream.format.channels == 1) { "expected mono, got ${stream.format.channels} channels" }
            val bytes = stream.readBytes()
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            return ShortArray(bytes.size / 2) { buffer.getShort(it * 2) }
        }
    }

    private fun maxScore(detector: WakeWordDetector, samples: ShortArray, chunkSize: Int = 320): Float {
        var max = 0f
        var i = 0
        while (i < samples.size) {
            val end = minOf(i + chunkSize, samples.size)
            val score = detector.process(samples.copyOfRange(i, end))
            if (score != null && score > max) max = score
            i = end
        }
        return max
    }

    @Test
    fun `detects the wake word in a real recording of it`() {
        newDetector().use { detector ->
            val score = maxScore(detector, readPcm16Mono16k("src/test/resources/wakeword/alexa_test.wav"))
            assertTrue("expected a high score for a genuine 'alexa' recording, got $score", score >= 0.5f)
        }
    }

    @Test
    fun `does not detect the wake word in a recording of a different phrase`() {
        newDetector().use { detector ->
            val score = maxScore(detector, readPcm16Mono16k("src/test/resources/wakeword/hey_mycroft_test.wav"))
            assertTrue("expected a low score for 'hey mycroft' against the alexa model, got $score", score < 0.5f)
        }
    }
}
