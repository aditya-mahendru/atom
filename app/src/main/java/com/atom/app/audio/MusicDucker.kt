package com.atom.app.audio

import com.atom.app.music.MusicController
import com.atom.app.music.MusicResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val DUCK_FRACTION = 0.2

/**
 * Lowers whatever's playing on the active Spotify Connect device while Atom is listening,
 * thinking, or speaking, and restores the original volume once the interaction ends - the same
 * idea as an Echo turning its own music down while you talk to it.
 *
 * [musicController] is nullable because it genuinely doesn't exist when no Spotify client ID is
 * configured (see CaptureService) - duck()/restore() are then both no-ops, not a reason to fail
 * the rest of the wake-word pipeline.
 *
 * A barge-in cancels the previous interaction's job to start a new one; its own `restore()` (run
 * under `NonCancellable` so cancellation doesn't skip it) can still be in flight when the new
 * job's `duck()` runs. Without the [mutex], `duck()` could read the still-ducked volume as the
 * "original" and later restore to that instead of the real one, leaving the music stuck quiet.
 */
class MusicDucker(private val musicController: MusicController?) {
    private val mutex = Mutex()
    private var restoreTo: Pair<String, Int>? = null

    suspend fun duck() = mutex.withLock {
        val controller = musicController ?: return@withLock
        val devices = (controller.listDevices() as? MusicResult.Devices)?.devices ?: return@withLock
        val active = devices.firstOrNull { it.isActive } ?: return@withLock
        // Null, not just 0, means this device has no remote volume control at all (see
        // SpotifyDevice) - there's nothing to lower or later restore.
        val originalPercent = active.volumePercent ?: return@withLock
        restoreTo = active.id to originalPercent
        controller.setVolume(active.id, (originalPercent * DUCK_FRACTION).toInt())
        Unit
    }

    suspend fun restore() = mutex.withLock {
        val (deviceId, percent) = restoreTo ?: return@withLock
        restoreTo = null
        musicController?.setVolume(deviceId, percent)
        Unit
    }
}
