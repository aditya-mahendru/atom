package com.atom.app.timers

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
private data class CancelReminderArgs(val name: String)

class CancelReminderTool(private val manager: ReminderManager) : Tool {
    override val name = "cancel_reminder"
    override val description = "Cancels a timer or alarm by name."
    override val parametersSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("name") { put("type", "string") }
        }
        putJsonArray("required") { add("name") }
    }

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val args = try {
            Json.decodeFromString<CancelReminderArgs>(argumentsJson)
        } catch (e: Exception) {
            return ToolOutcome.Failure("invalid arguments: ${e.message}")
        }

        val cancelled = manager.cancelByName(args.name)
        return if (cancelled != null) {
            ToolOutcome.Success("Cancelled \"${cancelled.name}\".")
        } else {
            ToolOutcome.Failure("no timer or alarm named \"${args.name}\" was found")
        }
    }
}
