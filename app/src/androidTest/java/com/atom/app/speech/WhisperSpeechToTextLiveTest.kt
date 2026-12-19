package com.atom.app.speech

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Story #4's one live check ("ten test sentences are transcribed, with accuracy recorded"): runs
 * ten synthetic (macOS `say`, resampled to 16kHz mono) test sentences through the real Whisper API
 * from the device, and prints a per-sentence and overall word-accuracy report to logcat.
 *
 * Needs a real API key, passed as an instrumentation argument so it's never committed or hardcoded:
 *   ./gradlew connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.whisperApiKey=sk-...
 *
 * Skips (not fails) if no key is provided, so a plain `connectedDebugAndroidTest` run (e.g. in
 * story 2/3's instrumented tests) doesn't require one.
 */
@RunWith(AndroidJUnit4::class)
class WhisperSpeechToTextLiveTest {
    private fun readWavAsPcm16(bytes: ByteArray): ShortArray {
        // Find the "data" chunk rather than assuming a fixed 44-byte header, in case the encoder
        // included extra chunks.
        val marker = byteArrayOf('d'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte())
        var dataStart = -1
        for (i in 0 until bytes.size - 4) {
            if (bytes[i] == marker[0] && bytes[i + 1] == marker[1] && bytes[i + 2] == marker[2] && bytes[i + 3] == marker[3]) {
                dataStart = i + 8 // "data" + 4-byte chunk size
                break
            }
        }
        check(dataStart in 0..bytes.size) { "no data chunk found in WAV" }
        val buffer = ByteBuffer.wrap(bytes, dataStart, bytes.size - dataStart).order(ByteOrder.LITTLE_ENDIAN)
        val samples = ShortArray((bytes.size - dataStart) / 2)
        for (i in samples.indices) samples[i] = buffer.getShort()
        return samples
    }

    private fun normalize(text: String) =
        text.lowercase().filter { it.isLetterOrDigit() || it.isWhitespace() }.trim().split(Regex("\\s+"))

    private fun wordAccuracy(expected: List<String>, actual: List<String>): Double {
        val matched = expected.zip(actual).count { (e, a) -> e == a }
        return matched.toDouble() / expected.size
    }

    @Test
    fun transcribeTenSentencesAndReportAccuracy() = runBlocking {
        val apiKey = InstrumentationRegistry.getArguments().getString("whisperApiKey")
        if (apiKey.isNullOrBlank()) {
            println("WhisperSpeechToTextLiveTest: skipped (no whisperApiKey instrumentation argument provided)")
            return@runBlocking
        }

        // .context (the test's own package), not .targetContext (the app under test): these
        // assets are bundled into the androidTest APK, not app-debug.apk.
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val groundTruth = assets.open("stt-test-sentences/ground_truth.txt").bufferedReader().readLines()
            .associate { line ->
                val (n, text) = line.split(": ", limit = 2)
                n.trim().toInt() to text.trim()
            }

        val stt = WhisperSpeechToText(apiKey = { apiKey })
        val accuracies = mutableListOf<Double>()
        val report = StringBuilder("\n=== Whisper transcription accuracy (${groundTruth.size} sentences) ===\n")

        for (n in 1..groundTruth.size) {
            val expectedText = groundTruth.getValue(n)
            val wavBytes = assets.open("stt-test-sentences/sentence_$n.wav").use { it.readBytes() }
            val samples = readWavAsPcm16(wavBytes)

            when (val result = stt.transcribe(samples, sampleRateHz = 16_000)) {
                is TranscriptionResult.Success -> {
                    val accuracy = wordAccuracy(normalize(expectedText), normalize(result.text))
                    accuracies.add(accuracy)
                    report.append("$n. expected=\"$expectedText\" got=\"${result.text}\" accuracy=${"%.0f".format(accuracy * 100)}%\n")
                }
                else -> {
                    accuracies.add(0.0)
                    report.append("$n. expected=\"$expectedText\" FAILED: $result\n")
                }
            }
        }

        val overall = accuracies.average()
        report.append("Overall word accuracy: ${"%.1f".format(overall * 100)}%\n")
        println(report)

        if (accuracies.any { it == 0.0 }) fail("One or more sentences failed to transcribe at all - see log above")
        assertTrue("Overall accuracy $overall was below the 70% sanity floor", overall >= 0.7)
    }
}
