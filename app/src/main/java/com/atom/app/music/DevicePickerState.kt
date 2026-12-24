package com.atom.app.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How a device row should read in the picker - [DevicePickerState.statusFor]'s output, kept
 * separate from [SpotifyDevice] since it depends on the in-progress transfer, not just the raw
 * device data Spotify sent. */
enum class DeviceRowStatus { PLAYING_HERE, CONNECTING, AVAILABLE }

/**
 * Tracks a "Play on <device>" selection between the tap and Spotify's own confirmation that the
 * transfer actually took - criterion 2 ("the screen confirms it only once Spotify reports it") means
 * a bare 204 from `transferPlayback` (which only means Spotify *accepted* the request) can't be
 * treated as confirmation; only a subsequent device-list poll showing the device active can.
 */
class DevicePickerState(private val clock: () -> Long = System::currentTimeMillis) {
    // Compose state, not a plain var: statusFor() is read during composition, and mutating a
    // plain field here would never trigger a recompose - markPending and onDevicesPolled are both
    // called from a coroutine, outside of composition entirely, so nothing else would ever notice
    // the change. mutableStateOf works the same as a plain field outside of Compose too (as the
    // unit tests for this class rely on), it just *also* notifies readers when there is one.
    private var pendingDeviceId by mutableStateOf<String?>(null)
    private var pendingSinceEpochMs: Long = 0

    fun markPending(deviceId: String) {
        pendingDeviceId = deviceId
        pendingSinceEpochMs = clock()
    }

    /** Feeds a fresh device list poll - clears the pending state once it confirms the chosen
     * device is now active, or once waiting has gone on long enough that it's more honest to let
     * the user try again than keep showing "Connecting..." forever. */
    fun onDevicesPolled(devices: List<SpotifyDevice>) {
        val pending = pendingDeviceId ?: return
        val confirmedActive = devices.any { it.id == pending && it.isActive }
        val timedOut = clock() - pendingSinceEpochMs >= PENDING_TIMEOUT_MS
        if (confirmedActive || timedOut) pendingDeviceId = null
    }

    fun statusFor(device: SpotifyDevice): DeviceRowStatus = when {
        device.id == pendingDeviceId -> DeviceRowStatus.CONNECTING
        device.isActive -> DeviceRowStatus.PLAYING_HERE
        else -> DeviceRowStatus.AVAILABLE
    }

    companion object {
        const val PENDING_TIMEOUT_MS = 15_000L
    }
}
