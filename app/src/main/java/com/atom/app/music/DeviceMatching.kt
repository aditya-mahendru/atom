package com.atom.app.music

/** Matching a spoken device name ("my MacBook") against Spotify's own device names ("Aditya's
 * MacBook Pro") against - case-insensitive substring in either direction, so either a shortened or
 * an exact name works. Kept separate from [TransferPlaybackTool] so the fuzzy-matching rules (one
 * match, no match, ambiguous) are testable without a [MusicController] at all. */
internal sealed interface DeviceMatchResult {
    data class Found(val device: SpotifyDevice) : DeviceMatchResult
    data object NoMatch : DeviceMatchResult
    data class Ambiguous(val candidates: List<SpotifyDevice>) : DeviceMatchResult
}

internal fun matchDevice(spokenName: String, devices: List<SpotifyDevice>): DeviceMatchResult {
    val needle = spokenName.trim().lowercase()
    // A blank needle would otherwise match every device below (every string contains ""), moving
    // playback to whatever device happens to come back first instead of refusing to guess.
    if (needle.isBlank()) return DeviceMatchResult.NoMatch

    // Checked before the fuzzy pass below: without this, naming a device exactly ("Office
    // Speaker") when a differently-named device also contains that text ("Office Speaker 2")
    // would come back ambiguous, even though one of the two is an exact match and the obvious
    // choice.
    devices.firstOrNull { it.name.lowercase() == needle }?.let { return DeviceMatchResult.Found(it) }

    val matches = devices.filter { device ->
        val haystack = device.name.lowercase()
        // haystack.isNotBlank() guards the same degenerate case as the needle check above, just
        // from the other side: without it, a device with an empty/blank name (Spotify's API
        // doesn't guarantee a non-empty one) would match any spoken name at all, since every
        // string contains "".
        haystack.isNotBlank() && (haystack.contains(needle) || needle.contains(haystack))
    }
    return when (matches.size) {
        0 -> DeviceMatchResult.NoMatch
        1 -> DeviceMatchResult.Found(matches.single())
        else -> DeviceMatchResult.Ambiguous(matches)
    }
}
