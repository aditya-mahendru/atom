package com.atom.app.timers

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema
import java.time.Instant

class ListRemindersTool(private val manager: ReminderManager) : Tool {
    override val name = "list_reminders"
    override val description = "Lists every active timer and alarm, with its name and when it fires."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome {
        val reminders = manager.list()
        if (reminders.isEmpty()) return ToolOutcome.Success("No timers or alarms are set.")

        val lines = reminders.joinToString("; ") { reminder ->
            val kind = if (reminder.kind == ReminderKind.TIMER) "timer" else "alarm"
            "$kind \"${reminder.name}\" at ${Instant.ofEpochMilli(reminder.fireAtEpochMillis)}"
        }
        return ToolOutcome.Success(lines)
    }
}
