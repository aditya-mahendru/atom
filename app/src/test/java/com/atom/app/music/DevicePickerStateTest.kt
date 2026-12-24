package com.atom.app.music

import org.junit.Assert.assertEquals
import org.junit.Test

private fun device(id: String, isActive: Boolean) = SpotifyDevice(id, "Device $id", "Speaker", isActive, isRestricted = false, volumePercent = 50)

class DevicePickerStateTest {
    @Test
    fun `before any selection, the active device reads as playing here and others as available`() {
        val state = DevicePickerState()

        assertEquals(DeviceRowStatus.PLAYING_HERE, state.statusFor(device("a", isActive = true)))
        assertEquals(DeviceRowStatus.AVAILABLE, state.statusFor(device("b", isActive = false)))
    }

    @Test
    fun `a just-selected device reads as connecting, not yet playing here`() {
        val state = DevicePickerState()

        state.markPending("b")

        assertEquals(DeviceRowStatus.CONNECTING, state.statusFor(device("b", isActive = false)))
    }

    @Test
    fun `a poll showing the pending device active clears the pending state`() {
        val state = DevicePickerState()
        state.markPending("b")

        state.onDevicesPolled(listOf(device("a", isActive = false), device("b", isActive = true)))

        assertEquals(DeviceRowStatus.PLAYING_HERE, state.statusFor(device("b", isActive = true)))
    }

    @Test
    fun `a poll where the pending device still isn't active keeps it connecting`() {
        val state = DevicePickerState()
        state.markPending("b")

        state.onDevicesPolled(listOf(device("a", isActive = true), device("b", isActive = false)))

        assertEquals(DeviceRowStatus.CONNECTING, state.statusFor(device("b", isActive = false)))
    }

    @Test
    fun `pending clears after the timeout even without confirmation, so it doesn't hang forever`() {
        var now = 0L
        val state = DevicePickerState(clock = { now })
        state.markPending("b")

        now += DevicePickerState.PENDING_TIMEOUT_MS
        state.onDevicesPolled(listOf(device("a", isActive = true), device("b", isActive = false)))

        assertEquals(DeviceRowStatus.AVAILABLE, state.statusFor(device("b", isActive = false)))
    }
}
