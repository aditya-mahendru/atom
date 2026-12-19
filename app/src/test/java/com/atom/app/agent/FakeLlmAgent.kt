package com.atom.app.agent

/** A canned [LlmAgent] for tests of code that calls one, without exercising the real tool-calling
 * loop at all - that loop has its own tests against [FakeChatModel] in [OpenAiLlmAgentTest]. */
class FakeLlmAgent(private val result: AgentResult = AgentResult.Success("ok")) : LlmAgent {
    var lastUserText: String? = null
        private set

    override suspend fun respond(userText: String): AgentResult {
        lastUserText = userText
        return result
    }
}
