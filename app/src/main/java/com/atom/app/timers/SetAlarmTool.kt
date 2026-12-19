package com.atom.app.timers

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
private data class SetAlarmArgs(val name: String, @SerialName("fire_at") val fireAt: String)

/**
 * Takes an absolute ISO-8601 date-time rather than a natural-language time, deliberately: the
 * model already has [com.atom.app.agent.CurrentTimeTool] and is capable enough at date arithmetic
 * ("7am tomorrow" -> a concrete timestamp) that a custom natural-language time parser here would
 * just be reimplementing what the model already does, worse.
 */
class SetAlarmTool(private val manager: ReminderManager) : Tool {
    override val name = "set_alarm"
    override val description =
        "Sets a named alarm that rings at an absolute date and time. Use current_time and your own " +
            "date arithmetic to compute fire_at as an ISO-8601 date-time with a UTC offset."
    override val parametersSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("name") { put("type", "string") }
            putJsonObject("fire_at") {
                put("type", "string")
                put("description", "ISO-8601 date-time with a UTC offset, e.g. 2026-12-20T07:00:00-05:00")
            }
        }
        putJsonArray("required") { add("name"); add("fire_at") }
    }

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val args = try {
            Json.decodeFromString<SetAlarmArgs>(argumentsJson)
        } catch (e: Exception) {
            return ToolOutcome.Failure("invalid arguments: ${e.message}")
        }
        val instant = try {
            OffsetDateTime.parse(args.fireAt).toInstant()
        } catch (e: DateTimeParseException) {
            return ToolOutcome.Failure("fire_at must be an ISO-8601 date-time with a UTC offset, e.g. 2026-12-20T07:00:00-05:00")
        }

        val created = manager.create(args.name, ReminderKind.ALARM, instant.toEpochMilli())
        return if (created != null) {
            ToolOutcome.Success("Alarm \"${args.name}\" set for ${args.fireAt}.")
        } else {
            ToolOutcome.Failure("couldn't schedule the alarm - the exact-alarm permission isn't granted")
        }
    }
}
