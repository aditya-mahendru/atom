package com.atom.app.display

import org.junit.Assert.assertEquals
import org.junit.Test

class BurnInOffsetTest {
    @Test
    fun `cycles through the same offsets as the prototype`() {
        assertEquals(BurnInOffset(0, 0), burnInOffsetFor(0))
        assertEquals(BurnInOffset(3, 2), burnInOffsetFor(1))
        assertEquals(BurnInOffset(5, 0), burnInOffsetFor(2))
        assertEquals(BurnInOffset(-5, 0), burnInOffsetFor(6))
    }

    @Test
    fun `wraps around for minutes past the cycle length`() {
        assertEquals(burnInOffsetFor(0), burnInOffsetFor(8))
        assertEquals(burnInOffsetFor(1), burnInOffsetFor(9))
    }
}
