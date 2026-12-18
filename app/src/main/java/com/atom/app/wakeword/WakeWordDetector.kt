package com.atom.app.wakeword

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.util.Random

/**
 * Matches openwakeword's own session settings (model.py pins both to 1). These models are small
 * and called every 80ms; ONNX Runtime's default thread pool (one thread per core, per session)
 * made this burn ~300% CPU continuously for what should be a lightweight background task.
 */
private fun lightweightSessionOptions() = OrtSession.SessionOptions().apply {
    setInterOpNumThreads(1)
    setIntraOpNumThreads(1)
}

private const val MEL_BINS = 32
private const val EMBEDDING_DIM = 96

// openWakeWord's native processing unit: 80ms @ 16kHz. See app/src/main/assets/wakeword/NOTICE.md
// for what these models are and their (non-commercial) license.
private const val SAMPLE_CHUNK = 1280

// A chunk plus 3 melspectrogram hops (3 * 160 samples) of lookback, so the STFT windowing at the
// start of the new chunk is numerically consistent with a non-streaming computation over the same
// audio - without this, frames right at a chunk boundary come out slightly different.
private const val CONTEXT_SAMPLES = 1760

private const val MELSPEC_WINDOW = 76 // melspectrogram frames consumed per embedding
private const val MELSPEC_STEP = 8
private const val MELSPEC_MAX_LEN = 970 // ~10s of melspectrogram history

// Specific to the stock "alexa" classifier's input shape (1, 16, 96); a different wakeword model
// could expect a different frame count (openWakeWord reads this from the model itself).
private const val FEATURE_WINDOW = 16
private const val FEATURE_MAX_LEN = 120 // ~10s of embedding history

// openWakeWord zeroes the first 5 predictions while the streaming buffers are still settling.
private const val WARMUP_PREDICTIONS = 5

/** Scores audio frames for wake-word likelihood; lets [WakeWordMonitor]'s debounce logic be unit-tested without a real model. */
interface AudioScorer {
    var threshold: Float

    /** Returns the latest detection score in [0, 1], or null if this call produced no new score yet. */
    fun process(frame: ShortArray): Float?
}

/**
 * A fixed-capacity FIFO of float frames (each a fixed-size FloatArray), avoiding the
 * list-copy-per-read cost of `ArrayDeque<FloatArray>().toList().takeLast(n)` in a loop that runs
 * every 80ms forever. Backed by one flat array so reading the last [n] frames is index arithmetic,
 * not an allocation.
 */
private class FrameRing(capacityFrames: Int, private val frameSize: Int) {
    private val data = FloatArray(capacityFrames * frameSize)
    private var start = 0 // index (in frames) of the oldest frame
    var size = 0 // current number of valid frames
        private set
    private val capacity = capacityFrames

    fun addLast(frame: FloatArray) {
        val writeSlot = (start + size) % capacity
        frame.copyInto(data, writeSlot * frameSize)
        if (size < capacity) {
            size++
        } else {
            start = (start + 1) % capacity // overwritten the oldest; it's no longer in the ring
        }
    }

    /** Copies the last [n] frames (oldest to newest) into a single flat array, for tensor input. */
    fun copyLastFlat(n: Int): FloatArray {
        require(n <= size) { "asked for last $n frames but only $size are buffered" }
        val out = FloatArray(n * frameSize)
        val firstIndex = start + size - n
        for (i in 0 until n) {
            val slot = (firstIndex + i) % capacity
            System.arraycopy(data, slot * frameSize, out, i * frameSize, frameSize)
        }
        return out
    }
}

/**
 * A stock openWakeWord model ("alexa"), ported from openwakeword's Python streaming pipeline:
 * raw audio -> melspectrogram -> speech-embedding -> per-wakeword classifier, all ONNX models run
 * via ai.onnxruntime. The buffering algorithm here (window/step/lookback sizes, warm-up behavior)
 * was reverse-engineered from openwakeword/utils.py and openwakeword/model.py and validated against
 * the project's own reference implementation and test clips before being ported - see story #3.
 *
 * Call [process] with each new 16kHz mono PCM16 frame as it arrives; not thread-safe, so feed it
 * from a single coroutine/thread.
 */
class WakeWordDetector(
    melspectrogramModel: ByteArray,
    embeddingModel: ByteArray,
    wakeWordModel: ByteArray,
    override var threshold: Float = 0.5f,
) : AudioScorer, AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val melspecSession = env.createSession(melspectrogramModel, lightweightSessionOptions())
    private val embeddingSession = env.createSession(embeddingModel, lightweightSessionOptions())
    private val classifierSession = env.createSession(wakeWordModel, lightweightSessionOptions())
    private val melspecInputName = melspecSession.inputNames.first()
    private val embeddingInputName = embeddingSession.inputNames.first()
    private val classifierInputName = classifierSession.inputNames.first()

    // Fixed-capacity buffers reused every call instead of reallocating - this runs every 80ms, forever.
    private val accumulator = FloatArray(SAMPLE_CHUNK)
    private var accumulatorFill = 0
    private val rawHistory = FloatArray(CONTEXT_SAMPLES)
    private var rawHistoryFill = 0
    private val melspecBuffer = FrameRing(MELSPEC_MAX_LEN, MEL_BINS)
    private val featureBuffer = FrameRing(FEATURE_MAX_LEN, EMBEDDING_DIM)
    private var predictionsMade = 0

    init {
        repeat(MELSPEC_WINDOW) { melspecBuffer.addLast(FloatArray(MEL_BINS) { 1f }) }
        warmUp()
    }

    override fun process(frame: ShortArray): Float? {
        var latest: Float? = null
        var offset = 0
        while (offset < frame.size) {
            val take = minOf(SAMPLE_CHUNK - accumulatorFill, frame.size - offset)
            for (i in 0 until take) accumulator[accumulatorFill + i] = frame[offset + i].toFloat()
            accumulatorFill += take
            offset += take
            if (accumulatorFill == SAMPLE_CHUNK) {
                latest = processChunk(accumulator)
                accumulatorFill = 0
            }
        }
        return latest
    }

    private fun processChunk(chunk: FloatArray): Float {
        pushRawHistory(chunk)

        for (newFrame in melspectrogram(rawHistory, rawHistoryFill)) melspecBuffer.addLast(newFrame)

        val embedding = embed(melspecBuffer.copyLastFlat(MELSPEC_WINDOW), MELSPEC_WINDOW)
        featureBuffer.addLast(embedding)

        val score = classify(featureBuffer.copyLastFlat(FEATURE_WINDOW), FEATURE_WINDOW)
        predictionsMade++
        return if (predictionsMade <= WARMUP_PREDICTIONS) 0f else score
    }

    /** Appends [chunk] (always [SAMPLE_CHUNK] samples), keeping only the last [CONTEXT_SAMPLES]. */
    private fun pushRawHistory(chunk: FloatArray) {
        if (rawHistoryFill + chunk.size <= CONTEXT_SAMPLES) {
            chunk.copyInto(rawHistory, rawHistoryFill)
            rawHistoryFill += chunk.size
        } else {
            val overflow = rawHistoryFill + chunk.size - CONTEXT_SAMPLES
            System.arraycopy(rawHistory, overflow, rawHistory, 0, rawHistoryFill - overflow)
            chunk.copyInto(rawHistory, rawHistoryFill - overflow)
            rawHistoryFill = CONTEXT_SAMPLES
        }
    }

    private fun warmUp() {
        // Same priming openwakeword itself does: seed the embedding history from ~4s of noise,
        // so the classifier isn't looking at a feature buffer of all-identical placeholder frames
        // the moment real audio starts.
        val rng = Random(0)
        val noise = FloatArray(16_000 * 4) { (rng.nextInt(2001) - 1000).toFloat() }
        val spec = melspectrogram(noise, noise.size)
        var i = 0
        while (i + MELSPEC_WINDOW <= spec.size) {
            val window = FloatArray(MELSPEC_WINDOW * MEL_BINS)
            for (f in 0 until MELSPEC_WINDOW) spec[i + f].copyInto(window, f * MEL_BINS)
            featureBuffer.addLast(embed(window, MELSPEC_WINDOW))
            i += MELSPEC_STEP
        }
    }

    private fun melspectrogram(samples: FloatArray, length: Int): List<FloatArray> {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(samples, 0, length), longArrayOf(1, length.toLong())).use { input ->
            melspecSession.run(mapOf(melspecInputName to input)).use { result ->
                val buf = (result[0] as OnnxTensor).floatBuffer
                val frames = buf.remaining() / MEL_BINS
                // Arbitrary transform (matches openwakeword) to bring this ONNX model's output
                // closer to the original TensorFlow melspectrogram implementation's scale.
                return List(frames) { f -> FloatArray(MEL_BINS) { bin -> buf.get(f * MEL_BINS + bin) / 10f + 2f } }
            }
        }
    }

    private fun embed(flatMelspecWindow: FloatArray, windowFrames: Int): FloatArray {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(flatMelspecWindow), longArrayOf(1, windowFrames.toLong(), MEL_BINS.toLong(), 1)).use { input ->
            embeddingSession.run(mapOf(embeddingInputName to input)).use { result ->
                val buf = (result[0] as OnnxTensor).floatBuffer
                return FloatArray(EMBEDDING_DIM) { buf.get(it) }
            }
        }
    }

    private fun classify(flatFeatureWindow: FloatArray, windowFrames: Int): Float {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(flatFeatureWindow), longArrayOf(1, windowFrames.toLong(), EMBEDDING_DIM.toLong())).use { input ->
            classifierSession.run(mapOf(classifierInputName to input)).use { result ->
                return (result[0] as OnnxTensor).floatBuffer.get(0)
            }
        }
    }

    override fun close() {
        melspecSession.close()
        embeddingSession.close()
        classifierSession.close()
    }
}
