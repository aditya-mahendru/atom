package com.atom.app.timers

import com.atom.app.agent.Tool
import com.atom.app.agent.ToolOutcome
import com.atom.app.agent.noArgumentsSchema

/**
 * The LLM-routed fallback for silencing a ringing timer/alarm: [isStopCommand] only matches the
 * literal word "stop" without calling the LLM at all, so a phrasing like "turn off the alarm"
 * needs this tool to still work. [stopRinging] is injected (the real one sends
 * [RingingService.ACTION_STOP] via [android.content.Context.startService]) so this class's own
 * logic stays plain-JVM testable.
 */
class StopRingingTool(private val stopRinging: () -> Unit) : Tool {
    override val name = "stop_ringing"
    override val description = "Silences whichever timer or alarm is currently ringing."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome {
        if (RingingService.ringingReminderId.value == null) return ToolOutcome.Failure("nothing is currently ringing")

        stopRinging()
        return ToolOutcome.Success("Stopped the ringing.")
    }
}
