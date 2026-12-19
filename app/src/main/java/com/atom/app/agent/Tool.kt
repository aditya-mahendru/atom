package com.atom.app.agent

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What a [Tool] call returned - kept distinct from throwing so a failure can be fed back to the
 * model as part of the conversation instead of crashing the agent loop. */
sealed interface ToolOutcome {
    data class Success(val result: String) : ToolOutcome
    data class Failure(val message: String) : ToolOutcome
}

/** Something the agent can call by name, registered through this one interface so the loop never
 * has to special-case a particular tool (see [com.atom.app.agent.CurrentTimeTool] for the first). */
interface Tool {
    val name: String
    val description: String

    /** JSON Schema for the arguments, in OpenAI's function-calling shape. */
    val parametersSchema: JsonObject

    /** [argumentsJson] is the model's raw JSON-encoded arguments string; never throws - a failure
     * becomes [ToolOutcome.Failure] so the model can see it and decide how to respond. */
    suspend fun call(argumentsJson: String): ToolOutcome
}

/** The common case: a tool that takes no arguments. */
fun noArgumentsSchema(): JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {}
}
