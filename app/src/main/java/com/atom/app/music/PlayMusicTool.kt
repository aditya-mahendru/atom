package com.atom.app.music

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema

class PlayMusicTool(private val controller: MusicController) : Tool {
    override val name = "play_music"
    override val description = "Resumes Spotify playback on whichever device was last active."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome =
        controller.play().toToolOutcome("Resumed playback.")
}
