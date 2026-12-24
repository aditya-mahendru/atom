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
private data class TransferPlaybackArgs(@SerialName("device_name") val deviceName: String)

/** "Play this on my MacBook" - criterion 5 of story 19. Matches by name against the account's
 * currently available devices rather than taking an id, since that's what a voice request
 * actually gives us; an unclear or missing name gets a clarifying question back instead of
 * guessing, same as the rest of this agent's tools do for ambiguous input. */
class TransferPlaybackTool(private val controller: MusicController) : Tool {
    override val name = "play_music_on_device"
    override val description = "Moves Spotify playback to a named device on the account (e.g. \"play this on my MacBook\")."
    override val parametersSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("device_name") { put("type", "string") }
        }
        putJsonArray("required") { add("device_name") }
    }

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val args = try {
            Json.decodeFromString<TransferPlaybackArgs>(argumentsJson)
        } catch (e: Exception) {
            return ToolOutcome.Failure("invalid arguments: ${e.message}")
        }

        val devices = when (val result = controller.listDevices()) {
            is MusicResult.Devices -> result.devices
            else -> return result.toToolOutcome("")
        }

        return when (val match = matchDevice(args.deviceName, devices)) {
            is DeviceMatchResult.NoMatch -> ToolOutcome.Failure(
                "no device named \"${args.deviceName}\" found. Available devices: ${devices.joinToString { it.name }.ifEmpty { "none" }}",
            )
            is DeviceMatchResult.Ambiguous -> ToolOutcome.Failure(
                "\"${args.deviceName}\" matches more than one device: ${match.candidates.joinToString { it.name }}. Which one did you mean?",
            )
            is DeviceMatchResult.Found -> {
                if (match.device.isRestricted) {
                    ToolOutcome.Failure("\"${match.device.name}\" is a restricted device and can't be controlled remotely")
                } else {
                    controller.transferPlayback(match.device.id).toToolOutcome("Now playing on ${match.device.name}.")
                }
            }
        }
    }
}
