package com.atom.app.timers

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import java.time.Clock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
private data class SetTimerArgs(val name: String, @SerialName("duration_seconds") val durationSeconds: Long)

class SetTimerTool(
    private val manager: ReminderManager,
    private val clock: Clock = Clock.systemUTC(),
) : Tool {
    override val name = "set_timer"
    override val description = "Sets a named timer that rings after a duration, in seconds, counted from now."
    override val parametersSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("name") { put("type", "string") }
            putJsonObject("duration_seconds") { put("type", "integer") }
        }
        putJsonArray("required") { add("name"); add("duration_seconds") }
    }

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val args = try {
            Json.decodeFromString<SetTimerArgs>(argumentsJson)
        } catch (e: Exception) {
            return ToolOutcome.Failure("invalid arguments: ${e.message}")
        }
        if (args.durationSeconds <= 0) return ToolOutcome.Failure("duration_seconds must be positive")

        val triggerAtMillis = try {
            Math.addExact(clock.millis(), Math.multiplyExact(args.durationSeconds, 1000L))
        } catch (e: ArithmeticException) {
            return ToolOutcome.Failure("duration_seconds is too large")
        }

        val created = manager.create(args.name, ReminderKind.TIMER, triggerAtMillis)
        return if (created != null) {
            ToolOutcome.Success("Timer \"${args.name}\" set for ${args.durationSeconds} seconds from now.")
        } else {
            ToolOutcome.Failure("couldn't schedule the timer - the exact-alarm permission isn't granted")
        }
    }
}
