package com.atom.app.audio

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Test

class AtomMicLevelTest {
    @Test
    fun `empty frame normalizes to zero`() {
        assertEquals(0f, AtomMicLevel.normalizedRms(ShortArray(0)), 0.0001f)
    }

    @Test
    fun `silence normalizes to zero`() {
        assertEquals(0f, AtomMicLevel.normalizedRms(ShortArray(10)), 0.0001f)
    }

    @Test
    fun `a known amplitude normalizes against the reference level`() {
        val frame = ShortArray(100) { 1500 }
        val expected = (1500.0 / AtomMicLevel.NORMALIZATION_REFERENCE).toFloat()
        assertEquals(expected, AtomMicLevel.normalizedRms(frame), 0.0001f)
    }

    @Test
    fun `loud frames coerce to one instead of exceeding it`() {
        val frame = ShortArray(100) { Short.MAX_VALUE }
        assertEquals(1f, AtomMicLevel.normalizedRms(frame), 0.0001f)
    }

    @Test
    fun `rms, not peak, drives the level`() {
        // Mix of silence and one loud sample: RMS is far below the loud sample's own peak.
        val frame = ShortArray(100).also { it[0] = 30000 }
        val rms = sqrt(30000.0 * 30000.0 / 100) / AtomMicLevel.NORMALIZATION_REFERENCE
        assertEquals(rms.toFloat(), AtomMicLevel.normalizedRms(frame), 0.0001f)
    }
}
