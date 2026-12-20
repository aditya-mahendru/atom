package com.atom.app.display

import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownTest {
    @Test
    fun `under a minute still rounds up to one`() {
        assertEquals("in 1 min", countdownText(Duration.ofSeconds(20)))
    }

    @Test
    fun `minutes under an hour`() {
        assertEquals("in 12 min", countdownText(Duration.ofMinutes(12)))
    }

    @Test
    fun `exactly an hour`() {
        assertEquals("in 1 h 0 min", countdownText(Duration.ofHours(1)))
    }

    @Test
    fun `hours and minutes`() {
        assertEquals("in 1 h 15 min", countdownText(Duration.ofMinutes(75)))
    }

    @Test
    fun `rounds to the nearest minute`() {
        assertEquals("in 13 min", countdownText(Duration.ofSeconds(12 * 60 + 31)))
    }
}
