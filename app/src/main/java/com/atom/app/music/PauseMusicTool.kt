package com.atom.app.music

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema

class PauseMusicTool(private val controller: MusicController) : Tool {
    override val name = "pause_music"
    override val description = "Pauses Spotify playback."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome =
        controller.pause().toToolOutcome("Paused playback.")
}
