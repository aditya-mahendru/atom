package com.atom.app.music

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
private data class SeekMusicArgs(@SerialName("position_seconds") val positionSeconds: Long)

class SeekMusicTool(private val controller: MusicController) : Tool {
    override val name = "seek_music_position"
    override val description = "Jumps Spotify playback to a specific position, in seconds from the start of the current track."
    override val parametersSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("position_seconds") { put("type", "integer") }
        }
        putJsonArray("required") { add("position_seconds") }
    }

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val args = try {
            Json.decodeFromString<SeekMusicArgs>(argumentsJson)
        } catch (e: Exception) {
            return ToolOutcome.Failure("invalid arguments: ${e.message}")
        }
        if (args.positionSeconds < 0) return ToolOutcome.Failure("position_seconds must not be negative")

        return controller.seekTo(args.positionSeconds * 1000).toToolOutcome("Seeked to ${args.positionSeconds} seconds.")
    }
}
