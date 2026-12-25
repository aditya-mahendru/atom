package com.atom.app.audio

import com.atom.app.agent.AgentResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IsQuestionShapedReplyTest {
    @Test
    fun `a reply ending in a question mark is question-shaped`() {
        assertTrue(isQuestionShapedReply("For how long?"))
    }

    @Test
    fun `trailing whitespace after the question mark is ignored`() {
        assertTrue(isQuestionShapedReply("For how long? \n"))
    }

    @Test
    fun `a plain statement is not question-shaped`() {
        assertFalse(isQuestionShapedReply("Timer set for five minutes."))
    }

    @Test
    fun `a question mark elsewhere in the sentence does not count`() {
        assertFalse(isQuestionShapedReply("You asked \"why?\" earlier, and I set the timer."))
    }
}

class FollowUpListenerTest {
    @Test
    fun `a question-shaped reply triggers continued listening`() = runTest {
        val listened = mutableListOf<Unit>()
        val responded = mutableListOf<String>()
        val spoken = mutableListOf<String>()
        val listener = FollowUpListener(
            listen = { listened.add(Unit); "five minutes" },
            respond = { text -> responded.add(text); AgentResult.Success("Timer set for five minutes.") },
            speak = { text -> spoken.add(text) },
        )

        listener.listenWhileQuestioning("For how long?")

        assertEquals(1, listened.size)
        assertEquals(listOf("five minutes"), responded)
        assertEquals(listOf("Timer set for five minutes."), spoken)
    }

    @Test
    fun `a reply that is not a question never listens at all`() = runTest {
        var listenCalled = false
        val listener = FollowUpListener(
            listen = { listenCalled = true; "should never be heard" },
            respond = { AgentResult.Success("should never respond") },
            speak = { },
        )

        listener.listenWhileQuestioning("Timer set for five minutes.")

        assertFalse(listenCalled)
    }

    @Test
    fun `a timeout with no speech (listen's own leading-silence timeout) falls back`() = runTest {
        // Models the real listen(): CommandRecorder.recordUntilSilence's own leading-silence
        // timeout elapses with nobody having spoken, so it resolves to null after a delay rather
        // than failing fast - FollowUpListener must not add a second, shorter timeout on top that
        // could instead cut off a real, slower answer (the bug a review caught in an earlier
        // version of this class).
        var responded = false
        var spoken = false
        val listener = FollowUpListener(
            listen = { delay(3_000); null },
            respond = { responded = true; AgentResult.Success("should never happen") },
            speak = { spoken = true },
        )

        listener.listenWhileQuestioning("For how long?")

        assertFalse(responded)
        assertFalse(spoken)
    }

    @Test
    fun `a slow answer is not mistaken for a timeout`() = runTest {
        // The exact scenario the review caught: a real answer that simply takes a while to say
        // and transcribe (here, far longer than the old 10s wrapper) must still go through.
        var responded = false
        val listener = FollowUpListener(
            listen = { delay(20_000); "five minutes" },
            respond = { text -> responded = true; AgentResult.Success("Timer set for $text.") },
            speak = { },
        )

        listener.listenWhileQuestioning("For how long?")

        assertTrue(responded)
    }

    @Test
    fun `nothing usable heard (silence or a failed transcription) also falls back`() = runTest {
        var responded = false
        val listener = FollowUpListener(
            listen = { null },
            respond = { responded = true; AgentResult.Success("should never happen") },
            speak = { },
        )

        listener.listenWhileQuestioning("Which one did you mean?")

        assertFalse(responded)
    }

    @Test
    fun `a non-success agent result ends the loop without speaking`() = runTest {
        var spoken = false
        val listener = FollowUpListener(
            listen = { "five minutes" },
            respond = { AgentResult.Timeout },
            speak = { spoken = true },
        )

        listener.listenWhileQuestioning("For how long?")

        assertFalse(spoken)
    }

    @Test
    fun `a chain of question-shaped replies keeps listening across multiple turns`() = runTest {
        val replies = mutableListOf("Which timer?", "For how long?", "Timer cancelled.")
        var turn = 0
        val spoken = mutableListOf<String>()
        val listener = FollowUpListener(
            listen = { "turn $turn" },
            respond = {
                val reply = replies[turn]
                turn++
                AgentResult.Success(reply)
            },
            speak = { text -> spoken.add(text) },
        )

        listener.listenWhileQuestioning("Which one did you mean?")

        assertEquals(listOf("Which timer?", "For how long?", "Timer cancelled."), spoken)
        assertEquals(3, turn)
    }
}
