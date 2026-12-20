package com.atom.app.display

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class NightDimmingTest {
    @Test
    fun `full brightness during the day`() {
        assertEquals(1f, displayAlphaAt(LocalTime.of(14, 0)))
        assertEquals(1f, displayAlphaAt(LocalTime.of(6, 0)))
        assertEquals(1f, displayAlphaAt(LocalTime.of(21, 59)))
    }

    @Test
    fun `dimmed late at night`() {
        assertEquals(0.35f, displayAlphaAt(LocalTime.of(22, 0)))
        assertEquals(0.35f, displayAlphaAt(LocalTime.of(23, 30)))
    }

    @Test
    fun `dimmed past midnight, before morning - the window spans midnight`() {
        assertEquals(0.35f, displayAlphaAt(LocalTime.of(0, 0)))
        assertEquals(0.35f, displayAlphaAt(LocalTime.of(5, 59)))
    }
}
