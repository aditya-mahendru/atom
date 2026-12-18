package com.atom.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MainActivityTest {
    @Test
    fun `statusText reports idle when not listening`() {
        assertEquals("Atom is idle", statusText(isListening = false))
    }

    @Test
    fun `statusText reports listening when active`() {
        assertEquals("Atom is listening", statusText(isListening = true))
    }
}
