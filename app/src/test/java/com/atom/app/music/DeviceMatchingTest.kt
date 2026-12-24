package com.atom.app.music

import org.junit.Assert.assertEquals
import org.junit.Test

private val macbook = SpotifyDevice("1", "Aditya's MacBook Pro", "Computer", isActive = false, isRestricted = false, volumePercent = 50)
private val office = SpotifyDevice("2", "Office Speaker", "Speaker", isActive = false, isRestricted = false, volumePercent = 30)
private val echo = SpotifyDevice("3", "Echo Dot", "Speaker", isActive = false, isRestricted = true, volumePercent = null)

class DeviceMatchingTest {
    @Test
    fun `an exact name matches`() {
        assertEquals(DeviceMatchResult.Found(office), matchDevice("Office Speaker", listOf(macbook, office, echo)))
    }

    @Test
    fun `a shortened, case-insensitive name still matches`() {
        assertEquals(DeviceMatchResult.Found(macbook), matchDevice("macbook", listOf(macbook, office, echo)))
    }

    @Test
    fun `no device name contains or is contained by the spoken name is no match`() {
        assertEquals(DeviceMatchResult.NoMatch, matchDevice("kitchen tablet", listOf(macbook, office, echo)))
    }

    @Test
    fun `a name matching more than one device is ambiguous`() {
        val anotherSpeaker = SpotifyDevice("4", "Bedroom Speaker", "Speaker", isActive = false, isRestricted = false, volumePercent = 20)

        val result = matchDevice("speaker", listOf(office, anotherSpeaker))

        assertEquals(DeviceMatchResult.Ambiguous(listOf(office, anotherSpeaker)), result)
    }

    @Test
    fun `a blank spoken name matches nothing, rather than every device`() {
        assertEquals(DeviceMatchResult.NoMatch, matchDevice("   ", listOf(macbook, office, echo)))
    }

    @Test
    fun `a device with a blank name doesn't match every spoken name`() {
        val blankNamed = SpotifyDevice("6", "", "Speaker", isActive = false, isRestricted = false, volumePercent = null)

        assertEquals(DeviceMatchResult.NoMatch, matchDevice("kitchen speaker", listOf(blankNamed)))
    }

    @Test
    fun `an exact name wins even when it's also a substring of another device's name`() {
        val officeSpeaker2 = SpotifyDevice("5", "Office Speaker 2", "Speaker", isActive = false, isRestricted = false, volumePercent = 40)

        val result = matchDevice("Office Speaker", listOf(office, officeSpeaker2))

        assertEquals(DeviceMatchResult.Found(office), result)
    }
}
