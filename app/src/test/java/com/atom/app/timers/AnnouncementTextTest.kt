package com.atom.app.timers

import org.junit.Assert.assertEquals
import org.junit.Test

class AnnouncementTextTest {
    @Test
    fun `a specific name gets the kind appended`() {
        assertEquals("Your pasta timer is done.", announcementText("pasta", "timer"))
        assertEquals("Your wake up alarm is done.", announcementText("wake up", "alarm"))
    }

    @Test
    fun `a name that's just the kind doesn't duplicate it`() {
        assertEquals("Your timer is done.", announcementText("timer", "timer"))
        assertEquals("Your alarm is done.", announcementText("alarm", "alarm"))
    }

    @Test
    fun `matching is case-insensitive`() {
        assertEquals("Your Timer is done.", announcementText("Timer", "timer"))
    }
}
