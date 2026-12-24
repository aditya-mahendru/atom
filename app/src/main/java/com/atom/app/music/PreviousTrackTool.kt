package com.atom.app.music

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema

class PreviousTrackTool(private val controller: MusicController) : Tool {
    override val name = "skip_to_previous_track"
    override val description = "Skips to the previous track in Spotify playback."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome =
        controller.previous().toToolOutcome("Skipped to the previous track.")
}
