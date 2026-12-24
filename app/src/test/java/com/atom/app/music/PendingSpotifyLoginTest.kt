package com.atom.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingSpotifyLoginTest {
    @Test
    fun `stores and consumes a pending login`() {
        val pending = PendingSpotifyLogin(FakeSharedPreferences())

        pending.store("the-verifier", "the-state")

        assertEquals(PendingLogin("the-verifier", "the-state"), pending.consume())
    }

    @Test
    fun `consuming clears it, so a second consume finds nothing`() {
        val pending = PendingSpotifyLogin(FakeSharedPreferences())
        pending.store("the-verifier", "the-state")

        pending.consume()

        assertNull(pending.consume())
    }

    @Test
    fun `nothing stored yet is reported as null`() {
        assertNull(PendingSpotifyLogin(FakeSharedPreferences()).consume())
    }
}
