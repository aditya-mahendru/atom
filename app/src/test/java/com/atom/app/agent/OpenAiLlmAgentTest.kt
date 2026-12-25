package com.atom.app.agent

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FailingTool(override val name: String = "broken_tool") : Tool {
    override val description = "a tool that always fails, for testing"
    override val parametersSchema = noArgumentsSchema()
    override suspend fun call(argumentsJson: String): ToolOutcome = throw IllegalStateException("tool exploded")
}

private class MutableClock(var instant: Instant) : Clock() {
    override fun getZone() = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?) = this
    override fun instant() = instant
}

class OpenAiLlmAgentTest {
    private fun agent(
        results: List<ChatModelResult>,
        tools: List<Tool> = listOf(CurrentTimeTool()),
        clock: Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
    ): Pair<OpenAiLlmAgent, FakeChatModel> {
        val model = FakeChatModel(results.toMutableList())
        return OpenAiLlmAgent(model, tools, clock) to model
    }

    @Test
    fun `a plain reply with no tool calls is returned as Success`() = runTest {
        val (agent, _) = agent(listOf(ChatModelResult.Reply("the answer is 4")))

        val result = agent.respond("what is 2 plus 2")

        assertEquals(AgentResult.Success("the answer is 4"), result)
    }

    @Test
    fun `the system prompt tells the model to ask rather than guess missing info`() = runTest {
        val (agent, model) = agent(listOf(ChatModelResult.Reply("for how long?")))

        agent.respond("set a timer")

        val systemMessage = model.calls.single().first { it.role == "system" }
        assertTrue(systemMessage.content!!.contains("ask a short clarifying question"))
    }

    @Test
    fun `a tool call is executed and its result fed back before the final reply`() = runTest {
        val (agent, model) = agent(
            listOf(
                ChatModelResult.ToolCalls(listOf(ToolCall(id = "call1", function = ToolCallFunction("current_time", "{}")))),
                ChatModelResult.Reply("it's morning"),
            ),
        )

        val result = agent.respond("what time is it")

        assertEquals(AgentResult.Success("it's morning"), result)
        val secondCallMessages = model.calls[1]
        val toolMessage = secondCallMessages.last()
        assertEquals("tool", toolMessage.role)
        assertEquals("call1", toolMessage.toolCallId)
    }

    @Test
    fun `a failing tool's error is fed back to the model instead of crashing the loop`() = runTest {
        val (agent, model) = agent(
            listOf(
                ChatModelResult.ToolCalls(listOf(ToolCall(id = "call1", function = ToolCallFunction("broken_tool", "{}")))),
                ChatModelResult.Reply("sorry, I couldn't check that"),
            ),
            tools = listOf(FailingTool()),
        )

        val result = agent.respond("do the broken thing")

        assertEquals(AgentResult.Success("sorry, I couldn't check that"), result)
        val toolMessage = model.calls[1].last()
        assertEquals("tool", toolMessage.role)
        assertTrue(toolMessage.content!!.contains("tool exploded"))
    }

    @Test
    fun `an unknown tool name also surfaces as a tool error, not a crash`() = runTest {
        val (agent, model) = agent(
            listOf(
                ChatModelResult.ToolCalls(listOf(ToolCall(id = "call1", function = ToolCallFunction("no_such_tool", "{}")))),
                ChatModelResult.Reply("ok"),
            ),
        )

        agent.respond("hello")

        assertTrue(model.calls[1].last().content!!.contains("no such tool"))
    }

    @Test
    fun `the loop gives up after the step cap instead of looping forever`() = runTest {
        val alwaysWantsATool = List(5) { ChatModelResult.ToolCalls(emptyList()) }
        val (agent, model) = agent(alwaysWantsATool)

        val result = agent.respond("keep going forever")

        assertEquals(AgentResult.StepLimitExceeded, result)
        assertEquals(5, model.calls.size)
    }

    @Test
    fun `a timeout and a network error are distinct results`() = runTest {
        val (timeoutAgent, _) = agent(listOf(ChatModelResult.Timeout))
        val (errorAgent, _) = agent(listOf(ChatModelResult.NetworkError("HTTP 500")))

        assertEquals(AgentResult.Timeout, timeoutAgent.respond("hi"))
        assertEquals(AgentResult.NetworkError("HTTP 500"), errorAgent.respond("hi"))
    }

    @Test
    fun `a follow-up asked soon after keeps the earlier turns`() = runTest {
        val clock = MutableClock(Instant.EPOCH)
        val (agent, model) = agent(
            listOf(ChatModelResult.Reply("first answer"), ChatModelResult.Reply("second answer")),
            clock = clock,
        )

        agent.respond("first question")
        clock.instant = clock.instant.plusSeconds(5)
        agent.respond("a follow-up")

        val secondCallMessages = model.calls[1]
        assertTrue(secondCallMessages.any { it.role == "user" && it.content == "first question" })
        assertTrue(secondCallMessages.any { it.role == "assistant" && it.content == "first answer" })
    }

    @Test
    fun `asking again after the follow-up window starts a fresh conversation`() = runTest {
        val clock = MutableClock(Instant.EPOCH)
        val (agent, model) = agent(
            listOf(ChatModelResult.Reply("first answer"), ChatModelResult.Reply("second answer")),
            clock = clock,
        )

        agent.respond("first question")
        clock.instant = clock.instant.plusSeconds(60)
        agent.respond("an unrelated question")

        val secondCallMessages = model.calls[1]
        assertFalse(secondCallMessages.any { it.role == "user" && it.content == "first question" })
    }

    @Test
    fun `markdown formatting is stripped from the final reply`() = runTest {
        val (agent, _) = agent(listOf(ChatModelResult.Reply("**Bold** and `code`")))

        val result = agent.respond("format this") as AgentResult.Success

        assertFalse(result.text.contains("*"))
        assertFalse(result.text.contains("`"))
        assertTrue(result.text.contains("Bold"))
        assertTrue(result.text.contains("code"))
    }

    @Test
    fun `a heading marker at the start of a line is stripped`() = runTest {
        val (agent, _) = agent(listOf(ChatModelResult.Reply("# Heading\nBody text")))

        val result = agent.respond("format this") as AgentResult.Success

        assertFalse(result.text.startsWith("#"))
        assertTrue(result.text.contains("Heading"))
        assertTrue(result.text.contains("Body text"))
    }

    @Test
    fun `a hash that isn't a heading marker, like a track number, survives`() = runTest {
        val (agent, _) = agent(listOf(ChatModelResult.Reply("Playing track #3 now")))

        val result = agent.respond("play music") as AgentResult.Success

        assertEquals("Playing track #3 now", result.text)
    }

    @Test
    fun `an underscore in a device name, not genuine emphasis, survives`() = runTest {
        val (agent, _) = agent(listOf(ChatModelResult.Reply("Turning on living_room_light now")))

        val result = agent.respond("turn on the light") as AgentResult.Success

        assertEquals("Turning on living_room_light now", result.text)
    }

    @Test
    fun `genuine underscore emphasis is still stripped`() = runTest {
        val (agent, _) = agent(listOf(ChatModelResult.Reply("That's _really_ cold outside")))

        val result = agent.respond("how cold is it") as AgentResult.Success

        assertEquals("That's really cold outside", result.text)
    }

    @Test
    fun `a follow-up window is measured from when the reply was ready, not when it was asked`() = runTest {
        val clock = MutableClock(Instant.EPOCH)
        val fake = FakeChatModel(
            mutableListOf(ChatModelResult.Reply("first answer"), ChatModelResult.Reply("second answer")),
        )
        // Simulates a slow first turn: 25s pass while the model call is in flight, so the reply
        // isn't actually ready until t=25s even though the question was asked at t=0.
        val slow = SlowChatModel(fake, clock, Duration.ofSeconds(25))
        val agent = OpenAiLlmAgent(slow, clock = clock)

        agent.respond("first question")
        // Asked 20s after the reply was ready (t=25), i.e. well within the 30s window - but 45s
        // after the question was originally asked, which the old (buggy) code measured from.
        clock.instant = clock.instant.plusSeconds(20)
        agent.respond("a follow-up")

        val secondCallMessages = fake.calls[1]
        assertTrue(secondCallMessages.any { it.role == "user" && it.content == "first question" })
    }
}

private class SlowChatModel(private val inner: ChatModel, private val clock: MutableClock, private val delay: Duration) : ChatModel {
    override suspend fun complete(messages: List<ChatMessage>, tools: List<Tool>): ChatModelResult {
        val result = inner.complete(messages, tools)
        clock.instant = clock.instant.plus(delay)
        return result
    }
}
