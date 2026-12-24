package com.atom.app.music

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema

class NextTrackTool(private val controller: MusicController) : Tool {
    override val name = "skip_to_next_track"
    override val description = "Skips to the next track in Spotify playback."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome =
        controller.next().toToolOutcome("Skipped to the next track.")
}
