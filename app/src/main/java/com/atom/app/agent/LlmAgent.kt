package com.atom.app.agent

/** What came back from asking the agent something - mirrors [com.atom.app.speech.TranscriptionResult]'s
 * shape so callers handle both the same way: timeouts and network errors are their own cases, and
 * a runaway tool-calling loop is a distinct, recoverable outcome rather than an exception. */
sealed interface AgentResult {
    data class Success(val text: String) : AgentResult
    data object StepLimitExceeded : AgentResult
    data object Timeout : AgentResult
    data class NetworkError(val message: String) : AgentResult
}

/** A summary safe to put in logs: the real reply text is the user's business, and a network
 * error's message can echo request/response fragments. */
fun AgentResult.logSafeSummary(): String = when (this) {
    is AgentResult.Success -> "Success(${text.length} chars)"
    AgentResult.StepLimitExceeded -> "StepLimitExceeded"
    AgentResult.Timeout -> "Timeout"
    is AgentResult.NetworkError -> "NetworkError"
}

interface LlmAgent {
    /** Answers [userText]. Follow-ups asked soon after a previous call keep that call's context;
     * implementations define what "soon" means (see [OpenAiLlmAgent]'s follow-up window). */
    suspend fun respond(userText: String): AgentResult
}
