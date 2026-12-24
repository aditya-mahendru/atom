package com.atom.app.music

import com.atom.app.agent.ToolOutcome

/** Shared by every music [com.atom.app.agent.Tool]: turns a [MusicResult] from a control action
 * into the outcome the agent reports back, in the caller's own words for the one result that
 * means the action actually happened. */
internal fun MusicResult.toToolOutcome(onSuccess: String): ToolOutcome = when (this) {
    is MusicResult.Playing, MusicResult.Success, is MusicResult.Devices -> ToolOutcome.Success(onSuccess)
    MusicResult.NoActiveDevice -> ToolOutcome.Failure("nothing is currently playing on any Spotify device")
    MusicResult.SignedOut -> ToolOutcome.Failure("Spotify isn't signed in")
    MusicResult.RateLimited -> ToolOutcome.Failure("Spotify is rate-limiting requests right now - try again shortly")
    MusicResult.NetworkError -> ToolOutcome.Failure("couldn't reach Spotify - check the network connection")
    is MusicResult.UnknownError -> ToolOutcome.Failure("Spotify returned an unexpected error: $message")
}
