package com.atom.app.music

/** A test double: returns a pre-programmed result for every call, and records what was called. */
class FakeMusicController(var result: MusicResult = MusicResult.NoActiveDevice) : MusicController {
    var playCalls = 0
        private set
    var pauseCalls = 0
        private set
    var nextCalls = 0
        private set
    var previousCalls = 0
        private set
    var lastSeekPositionMs: Long? = null
        private set
    var lastTransferDeviceId: String? = null
        private set
    var lastVolumeCall: Pair<String, Int>? = null
        private set

    override suspend fun nowPlaying(): MusicResult = result

    override suspend fun play(): MusicResult {
        playCalls++
        return result
    }

    override suspend fun pause(): MusicResult {
        pauseCalls++
        return result
    }

    override suspend fun next(): MusicResult {
        nextCalls++
        return result
    }

    override suspend fun previous(): MusicResult {
        previousCalls++
        return result
    }

    override suspend fun seekTo(positionMs: Long): MusicResult {
        lastSeekPositionMs = positionMs
        return result
    }

    override suspend fun listDevices(): MusicResult = result

    override suspend fun transferPlayback(deviceId: String): MusicResult {
        lastTransferDeviceId = deviceId
        return result
    }

    override suspend fun setVolume(deviceId: String, percent: Int): MusicResult {
        lastVolumeCall = deviceId to percent
        return result
    }
}
