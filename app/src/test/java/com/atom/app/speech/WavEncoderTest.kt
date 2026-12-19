package com.atom.app.speech

import java.io.ByteArrayInputStream
import javax.sound.sampled.AudioSystem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WavEncoderTest {
    @Test
    fun `a real WAV decoder reads back the exact samples and format`() {
        val samples = shortArrayOf(0, 1, -1, 32767, -32768, 1234, -1234)
        val wav = WavEncoder.encode(samples, sampleRateHz = 16_000)

        AudioSystem.getAudioInputStream(ByteArrayInputStream(wav)).use { stream ->
            assertEquals(16_000f, stream.format.sampleRate)
            assertEquals(1, stream.format.channels)
            assertEquals(16, stream.format.sampleSizeInBits)

            val bytes = stream.readBytes()
            val decoded = ShortArray(bytes.size / 2)
            for (i in decoded.indices) {
                // WAV is little-endian.
                decoded[i] = ((bytes[i * 2].toInt() and 0xFF) or (bytes[i * 2 + 1].toInt() shl 8)).toShort()
            }
            assertArrayEquals(samples, decoded)
        }
    }

    @Test
    fun `header declares the correct data size`() {
        val samples = ShortArray(100)
        val wav = WavEncoder.encode(samples, sampleRateHz = 16_000)

        assertEquals(44 + 200, wav.size) // 44-byte header + 100 samples * 2 bytes
    }
}
