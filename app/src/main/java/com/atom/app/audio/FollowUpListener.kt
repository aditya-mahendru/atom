package com.atom.app.audio

import com.atom.app.agent.AgentResult

/**
 * True if [reply] reads as a question Atom is waiting on an answer for - the simplest possible
 * signal, since neither [AgentResult] nor the chat-completions wire format ([com.atom.app.agent.ChatModelResult])
 * carries anything more structured (no "expects a reply" field) to use instead.
 */
fun isQuestionShapedReply(reply: String): Boolean = reply.trim().endsWith("?")

/**
 * Keeps a conversation going after a question-shaped reply, without requiring a fresh wake-word
 * detection for the user's answer. [listen] already covers recording the next utterance and
 * transcribing it, returning null for "nothing usable heard" - no response within a reasonable
 * timeout (the real [listen] is [com.atom.app.speech.CommandRecorder.recordUntilSilence]'s own
 * leading-silence allowance, already 3s - see its `leadingSilenceTimeoutMs`), or a failed
 * transcription (the real [listen] is backed by [com.atom.app.speech.WhisperSpeechToText], which
 * has its own OkHttp connect/read timeouts). Deliberately *not* wrapped in a second, shorter
 * timeout here on top of those: an earlier version did, and it could cut off a real answer that
 * simply took a while to say or to transcribe over the network - the same way the original
 * wake-word-triggered turn never adds an extra timeout around its own recording/transcription
 * either. [respond] is the exact same [com.atom.app.agent.LlmAgent.respond] call every other turn
 * uses, so it reuses that agent's own short-window follow-up context (story #5) rather than this
 * class keeping any conversation state of its own. [speak] plays a new reply. Loops for as long as
 * each new reply is itself question-shaped; nothing heard, or a reply that isn't an
 * [AgentResult.Success], ends the loop so the caller falls back to wake-word-only listening.
 */
class FollowUpListener(
    private val listen: suspend () -> String?,
    private val respond: suspend (String) -> AgentResult,
    private val speak: suspend (String) -> Unit,
) {
    suspend fun listenWhileQuestioning(reply: String) {
        var current = reply
        while (isQuestionShapedReply(current)) {
            val heard = listen() ?: return
            val result = respond(heard)
            if (result !is AgentResult.Success) return
            speak(result.text)
            current = result.text
        }
    }
}
