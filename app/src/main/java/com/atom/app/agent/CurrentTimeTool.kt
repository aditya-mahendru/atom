package com.atom.app.agent

import java.time.Clock
import java.time.ZonedDateTime

/** The first registered tool: lets the model answer "what time is it" / reason about dates
 * without baking "now" into the system prompt (which would go stale the moment it's cached). */
class CurrentTimeTool(private val clock: Clock = Clock.systemDefaultZone()) : Tool {
    override val name = "current_time"
    override val description = "The current date and time, in ISO-8601, including the local UTC offset."
    override val parametersSchema = noArgumentsSchema()

    override suspend fun call(argumentsJson: String): ToolOutcome =
        ToolOutcome.Success(ZonedDateTime.now(clock).toString())
}
