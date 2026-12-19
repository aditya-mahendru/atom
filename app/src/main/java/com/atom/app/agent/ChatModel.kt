package com.atom.app.agent

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One turn in the conversation, in OpenAI's chat-completions wire shape: a plain message has
 * [content], an assistant message asking for tools has [toolCalls] instead, and a tool's result
 * is reported back with [toolCallId] linking it to the call that produced it. */
@Serializable
data class ChatMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ToolCall(
    val id: String,
    // Always encoded, even though "function" is also the default: a ToolCall decoded from the
    // API's own response gets stored in conversation history and re-serialized on a later
    // follow-up turn, and without this it (and ToolSpec.type, same reason) would silently vanish
    // from the request the moment its value happened to equal the default.
    @EncodeDefault val type: String = "function",
    val function: ToolCallFunction,
)

@Serializable
data class ToolCallFunction(
    val name: String,
    val arguments: String,
)

/** What one round-trip to the model produced: either it's ready to speak, or it wants one or more
 * tools run first. Timeouts and network errors are distinct from both, same as [com.atom.app.speech.SpeechToText]. */
sealed interface ChatModelResult {
    data class Reply(val text: String) : ChatModelResult
    data class ToolCalls(val calls: List<ToolCall>) : ChatModelResult
    data object Timeout : ChatModelResult
    data class NetworkError(val message: String) : ChatModelResult
}

/**
 * The network boundary [OpenAiLlmAgent]'s tool-calling loop drives. Kept separate from [LlmAgent]
 * itself so the loop - step cap, tool execution, conversation memory - is unit-testable against a
 * fake model with no HTTP involved at all, per CLAUDE.md's interface+fake+cloud-impl convention.
 */
interface ChatModel {
    suspend fun complete(messages: List<ChatMessage>, tools: List<Tool>): ChatModelResult
}
