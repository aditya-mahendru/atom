package com.atom.app.agent

/** Drives [OpenAiLlmAgent]'s loop without any HTTP: each call to [complete] consumes the next
 * scripted [ChatModelResult] from [script], and records the messages it was given so a test can
 * assert what history the loop actually sent (e.g. that a follow-up kept or dropped prior turns). */
class FakeChatModel(private val script: MutableList<ChatModelResult>) : ChatModel {
    val calls = mutableListOf<List<ChatMessage>>()

    override suspend fun complete(messages: List<ChatMessage>, tools: List<Tool>): ChatModelResult {
        calls.add(messages)
        check(script.isNotEmpty()) { "FakeChatModel ran out of scripted results after ${calls.size} calls" }
        return script.removeAt(0)
    }
}
