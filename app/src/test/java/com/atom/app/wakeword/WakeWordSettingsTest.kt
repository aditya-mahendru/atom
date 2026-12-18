package com.atom.app.wakeword

import org.junit.Assert.assertThrows
import org.junit.Test

class WakeWordSettingsTest {
    @Test
    fun `accepts thresholds within 0 and 1`() {
        validateThreshold(0f)
        validateThreshold(0.5f)
        validateThreshold(1f)
    }

    @Test
    fun `rejects thresholds outside 0 and 1`() {
        assertThrows(IllegalArgumentException::class.java) { validateThreshold(-0.01f) }
        assertThrows(IllegalArgumentException::class.java) { validateThreshold(1.01f) }
    }
}
