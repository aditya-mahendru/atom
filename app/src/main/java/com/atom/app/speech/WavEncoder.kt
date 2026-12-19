package com.atom.app.speech

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Encodes mono PCM16 samples as a WAV file (the format the Whisper API accepts, among others). */
object WavEncoder {
    private const val BITS_PER_SAMPLE = 16
    private const val CHANNELS = 1

    fun encode(samples: ShortArray, sampleRateHz: Int): ByteArray {
        val dataSize = samples.size * 2
        val byteRate = sampleRateHz * CHANNELS * BITS_PER_SAMPLE / 8
        val blockAlign = CHANNELS * BITS_PER_SAMPLE / 8

        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16) // fmt chunk size
        buffer.putShort(1) // audio format: PCM
        buffer.putShort(CHANNELS.toShort())
        buffer.putInt(sampleRateHz)
        buffer.putInt(byteRate)
        buffer.putShort(blockAlign.toShort())
        buffer.putShort(BITS_PER_SAMPLE.toShort())
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)
        for (s in samples) buffer.putShort(s)
        return buffer.array()
    }
}
