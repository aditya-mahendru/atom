package com.atom.app.agent

import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException

private const val MAX_TOOL_STEPS = 5
private val FOLLOW_UP_WINDOW: Duration = Duration.ofSeconds(30)

// Markdown stripping is deliberately narrow: only patterns that are *structurally* markdown, so
// plain content that happens to use these characters - "C#", "track #3", "living_room_light" -
// survives untouched.
private val HEADING_LINE = Regex("(?m)^#{1,6}\\s+")
private val BOLD_OR_ITALIC = Regex("\\*{1,3}([^*]+?)\\*{1,3}")

// Unlike BOLD_OR_ITALIC, underscore emphasis needs word-boundary checks: a bare "_{1,3}([^_]+?)_{1,3}"
// also matches the underscores inside a device/room name like "living_room_light" (every
// underscore there sits between two word characters, i.e. "intraword" - never genuine emphasis).
private val UNDERSCORE_EMPHASIS = Regex("(?<!\\w)_{1,3}([^_]+?)_{1,3}(?!\\w)")
private val BACKTICKS = Regex("`+")
private val EXTRA_SPACES = Regex(" {2,}")

private const val DEFAULT_SYSTEM_PROMPT =
    "You are Atom, a voice assistant. Your replies are spoken aloud, not displayed, so keep them " +
        "short - one or two sentences - and never use markdown formatting (no asterisks, headers, " +
        "bullet points or code blocks). If a tool call needs information the user didn't give you " +
        "(like how long a timer should run), ask a short clarifying question instead of guessing a " +
        "value."

/**
 * Drives the tool-calling loop against a [ChatModel] (the real one is [OpenAiChatModel], talking
 * to OpenAI's chat-completions API with model `gpt-6-luna`). Keeps its own conversation history so
 * a follow-up asked within [FOLLOW_UP_WINDOW] of the last reply still has that reply's context;
 * asking again later starts a fresh conversation instead of growing the history forever.
 */
class OpenAiLlmAgent(
    private val model: ChatModel,
    private val tools: List<Tool> = listOf(CurrentTimeTool()),
    private val clock: Clock = Clock.systemDefaultZone(),
    private val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
) : LlmAgent {
    private val history = mutableListOf<ChatMessage>()
    private var lastInteractionAt: Instant? = null

    override suspend fun respond(userText: String): AgentResult {
        val last = lastInteractionAt
        if (last == null || Duration.between(last, Instant.now(clock)) > FOLLOW_UP_WINDOW) {
            history.clear()
            history.add(ChatMessage(role = "system", content = systemPrompt))
        }
        history.add(ChatMessage(role = "user", content = userText))

        // The window is measured from when the reply is ready, not when it was asked - a slow
        // turn (network latency, several tool-calling steps) shouldn't eat into the time the user
        // actually has to ask a follow-up.
        val result = runToolCallingLoop()
        lastInteractionAt = Instant.now(clock)
        return result
    }

    private suspend fun runToolCallingLoop(): AgentResult {
        repeat(MAX_TOOL_STEPS) {
            when (val result = model.complete(history.toList(), tools)) {
                is ChatModelResult.Reply -> {
                    val reply = stripMarkdown(result.text)
                    history.add(ChatMessage(role = "assistant", content = reply))
                    return AgentResult.Success(reply)
                }
                is ChatModelResult.ToolCalls -> {
                    history.add(ChatMessage(role = "assistant", toolCalls = result.calls))
                    for (call in result.calls) {
                        history.add(
                            ChatMessage(role = "tool", toolCallId = call.id, content = runTool(call)),
                        )
                    }
                }
                ChatModelResult.Timeout -> return AgentResult.Timeout
                is ChatModelResult.NetworkError -> return AgentResult.NetworkError(result.message)
            }
        }
        return AgentResult.StepLimitExceeded
    }

    private suspend fun runTool(call: ToolCall): String {
        val tool = tools.find { it.name == call.function.name }
            ?: return "Error: no such tool \"${call.function.name}\""
        val outcome = try {
            tool.call(call.function.arguments)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolOutcome.Failure(e.message ?: e::class.simpleName ?: "tool failed")
        }
        return when (outcome) {
            is ToolOutcome.Success -> outcome.result
            is ToolOutcome.Failure -> "Error: ${outcome.message}"
        }
    }
}

private fun stripMarkdown(text: String): String =
    text
        .replace(HEADING_LINE, "")
        .replace(BOLD_OR_ITALIC) { it.groupValues[1] }
        .replace(UNDERSCORE_EMPHASIS) { it.groupValues[1] }
        .replace(BACKTICKS, "")
        .replace(EXTRA_SPACES, " ")
        .trim()
