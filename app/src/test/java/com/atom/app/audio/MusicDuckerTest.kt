package com.atom.app.audio

import com.atom.app.music.FakeMusicController
import com.atom.app.music.MusicController
import com.atom.app.music.MusicResult
import com.atom.app.music.SpotifyDevice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun device(id: String = "device-1", isActive: Boolean = true, volumePercent: Int? = 80) =
    SpotifyDevice(id = id, name = "Speaker", type = "Speaker", isActive = isActive, isRestricted = false, volumePercent = volumePercent)

/** Records call order, and can be told to suspend inside setVolume - for reproducing the race
 * between a barge-in's restore() and the next interaction's duck(). */
private class OrderedMusicController : MusicController {
    val events = mutableListOf<String>()
    var blockSetVolumeOn: CompletableDeferred<Unit>? = null

    override suspend fun nowPlaying() = MusicResult.NoActiveDevice
    override suspend fun play() = MusicResult.Success
    override suspend fun pause() = MusicResult.Success
    override suspend fun next() = MusicResult.Success
    override suspend fun previous() = MusicResult.Success
    override suspend fun seekTo(positionMs: Long) = MusicResult.Success
    override suspend fun transferPlayback(deviceId: String) = MusicResult.Success

    override suspend fun listDevices(): MusicResult {
        events += "listDevices"
        return MusicResult.Devices(listOf(device(volumePercent = 80)))
    }

    override suspend fun setVolume(deviceId: String, percent: Int): MusicResult {
        events += "setVolume($percent)"
        blockSetVolumeOn?.await()
        return MusicResult.Success
    }
}

class MusicDuckerTest {
    @Test
    fun `duck lowers the active device's volume`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(device(volumePercent = 80))))
        val ducker = MusicDucker(controller)

        ducker.duck()

        assertEquals("device-1" to 16, controller.lastVolumeCall)
    }

    @Test
    fun `restore sets it back to what it was before duck`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(device(volumePercent = 80))))
        val ducker = MusicDucker(controller)
        ducker.duck()

        ducker.restore()

        assertEquals("device-1" to 80, controller.lastVolumeCall)
    }

    @Test
    fun `restore without a prior duck does nothing`() = runTest {
        val controller = FakeMusicController()
        val ducker = MusicDucker(controller)

        ducker.restore()

        assertNull(controller.lastVolumeCall)
    }

    @Test
    fun `no active device means nothing to duck or restore`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(device(isActive = false))))
        val ducker = MusicDucker(controller)

        ducker.duck()
        ducker.restore()

        assertNull(controller.lastVolumeCall)
    }

    @Test
    fun `a device with no remote volume control is left alone`() = runTest {
        val controller = FakeMusicController(MusicResult.Devices(listOf(device(volumePercent = null))))
        val ducker = MusicDucker(controller)

        ducker.duck()
        ducker.restore()

        assertNull(controller.lastVolumeCall)
    }

    @Test
    fun `a null music controller is a no-op`() = runTest {
        val ducker = MusicDucker(musicController = null)

        ducker.duck()
        ducker.restore()
        // No crash is the assertion here.
    }

    @Test
    fun `duck waits for a still-in-flight restore instead of reading the ducked volume as original`() = runTest {
        val controller = OrderedMusicController()
        val ducker = MusicDucker(controller)
        ducker.duck() // events: listDevices, setVolume(16) - the "original" is now saved as 80

        // Simulate a barge-in: the old interaction's restore() is still in flight (its setVolume
        // network call hasn't returned) when the new interaction's duck() starts.
        val gate = CompletableDeferred<Unit>()
        controller.blockSetVolumeOn = gate
        val restoreJob = launch { ducker.restore() }
        yield() // let restoreJob reach and suspend inside setVolume(80)

        val duckJob = launch { ducker.duck() }
        yield()
        // Without the mutex, duck() would already have called listDevices() here, reading the
        // still-ducked 16% as if it were the original volume.
        assertEquals(listOf("listDevices", "setVolume(16)", "setVolume(80)"), controller.events)

        gate.complete(Unit)
        restoreJob.join()
        duckJob.join()
        assertEquals(
            listOf("listDevices", "setVolume(16)", "setVolume(80)", "listDevices", "setVolume(16)"),
            controller.events,
        )
    }
}
