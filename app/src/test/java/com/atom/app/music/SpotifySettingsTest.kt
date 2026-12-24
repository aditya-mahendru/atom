package com.atom.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifySettingsTest {
    @Test
    fun `no client ID stored yet is null`() {
        assertNull(SpotifySettings(FakeSharedPreferences()).clientId)
    }

    @Test
    fun `stores and reads back a client ID`() {
        val settings = SpotifySettings(FakeSharedPreferences())

        settings.clientId = "abc123"

        assertEquals("abc123", settings.clientId)
    }

    @Test
    fun `setting it to null clears it`() {
        val settings = SpotifySettings(FakeSharedPreferences())
        settings.clientId = "abc123"

        settings.clientId = null

        assertNull(settings.clientId)
    }
}
