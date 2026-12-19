package com.atom.app.timers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopCommandTest {
    @Test
    fun `plain stop is a stop command`() {
        assertTrue(isStopCommand("stop"))
    }

    @Test
    fun `case and trailing punctuation are ignored`() {
        assertTrue(isStopCommand("Stop."))
        assertTrue(isStopCommand("STOP!"))
        assertTrue(isStopCommand(" stop? "))
    }

    @Test
    fun `a longer sentence that merely contains stop is not a stop command`() {
        assertFalse(isStopCommand("stop telling me jokes"))
        assertFalse(isStopCommand("please stop"))
    }

    @Test
    fun `an unrelated command is not a stop command`() {
        assertFalse(isStopCommand("what time is it"))
    }
}
