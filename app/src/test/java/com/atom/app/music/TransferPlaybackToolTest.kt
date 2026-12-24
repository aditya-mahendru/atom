package com.atom.app.music

import com.atom.app.agent.ToolOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val macbook = SpotifyDevice("1", "Aditya's MacBook Pro", "Computer", isActive = false, isRestricted = false, volumePercent = 50)
private val restricted = SpotifyDevice("2", "Echo Dot", "Speaker", isActive = false, isRestricted = true, volumePercent = null)

class TransferPlaybackToolTest {
    @Test
    fun `a single matching device is transferred to and reports success`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(macbook, restricted)))

        val outcome = TransferPlaybackTool(controller).call("""{"device_name": "macbook"}""")

        assertEquals("1", controller.lastTransferDeviceId)
        assertTrue(outcome is ToolOutcome.Success)
    }

    @Test
    fun `an unmatched name lists the available devices instead of guessing`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(macbook, restricted)))

        val outcome = TransferPlaybackTool(controller).call("""{"device_name": "kitchen tablet"}""")

        assertEquals(null, controller.lastTransferDeviceId)
        val message = (outcome as ToolOutcome.Failure).message
        assertTrue(message.contains("Aditya's MacBook Pro"))
        assertTrue(message.contains("Echo Dot"))
    }

    @Test
    fun `an ambiguous name asks which device was meant, without transferring`() = runTest {
        val officeSpeaker = SpotifyDevice("3", "Office Speaker", "Speaker", isActive = false, isRestricted = false, volumePercent = 30)
        val bedroomSpeaker = SpotifyDevice("4", "Bedroom Speaker", "Speaker", isActive = false, isRestricted = false, volumePercent = 20)
        val controller = FakeMusicController(MusicResult.Devices(listOf(officeSpeaker, bedroomSpeaker)))

        val outcome = TransferPlaybackTool(controller).call("""{"device_name": "speaker"}""")

        assertEquals(null, controller.lastTransferDeviceId)
        val message = (outcome as ToolOutcome.Failure).message
        assertTrue(message.contains("Office Speaker"))
        assertTrue(message.contains("Bedroom Speaker"))
    }

    @Test
    fun `a restricted device is refused, not transferred to`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(restricted)))

        val outcome = TransferPlaybackTool(controller).call("""{"device_name": "echo"}""")

        assertEquals(null, controller.lastTransferDeviceId)
        assertTrue((outcome as ToolOutcome.Failure).message.contains("restricted"))
    }

    @Test
    fun `being signed out is reported without calling listDevices's result as a device match`() = runTest {
        val controller = FakeMusicController(MusicResult.SignedOut)

        val outcome = TransferPlaybackTool(controller).call("""{"device_name": "macbook"}""")

        assertTrue((outcome as ToolOutcome.Failure).message.contains("signed in"))
    }

    @Test
    fun `invalid arguments are rejected without calling the controller`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(macbook)))

        val outcome = TransferPlaybackTool(controller).call("{}")

        assertEquals(null, controller.lastTransferDeviceId)
        assertTrue(outcome is ToolOutcome.Failure)
    }
}
