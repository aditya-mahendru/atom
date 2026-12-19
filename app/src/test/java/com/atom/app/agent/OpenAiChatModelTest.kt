package com.atom.app.agent

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiChatModelTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun modelAgainst(server: MockWebServer, client: OkHttpClient = OkHttpClient()) =
        OpenAiChatModel(apiKey = { "test-key" }, client = client, baseUrl = server.url("/v1/chat/completions").toString())

    private val aMessage = listOf(ChatMessage(role = "user", content = "hi"))

    @Test
    fun `reasoning_effort is always sent, and absent optional fields are omitted, not null`() = runTest {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"hi"}}]}"""))
        val model = modelAgainst(server)

        model.complete(aMessage, emptyList())

        val requestBody = server.takeRequest().body.readUtf8()
        assertTrue(requestBody.contains(""""reasoning_effort":"none""""))
        assertFalse(requestBody.contains("null"))
    }

    @Test
    fun `a sent tool spec still includes type, even though it equals the default`() = runTest {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"hi"}}]}"""))
        val model = modelAgainst(server)

        model.complete(aMessage, listOf(CurrentTimeTool()))

        val requestBody = server.takeRequest().body.readUtf8()
        assertTrue(requestBody.contains(""""type":"function""""))
    }

    @Test
    fun `a tool call echoed back from history still includes type when re-sent`() = runTest {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"hi"}}]}"""))
        val model = modelAgainst(server)
        val historyWithAnEchoedToolCall = listOf(
            ChatMessage(
                role = "assistant",
                toolCalls = listOf(ToolCall(id = "call1", function = ToolCallFunction("current_time", "{}"))),
            ),
            ChatMessage(role = "tool", toolCallId = "call1", content = "2026-12-19T10:00:00Z"),
        )

        model.complete(historyWithAnEchoedToolCall, emptyList())

        val requestBody = server.takeRequest().body.readUtf8()
        assertTrue(requestBody.contains(""""type":"function""""))
    }

    @Test
    fun `a plain text choice is parsed as a Reply`() = runTest {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"hello there"}}]}"""))
        val model = modelAgainst(server)

        val result = model.complete(aMessage, emptyList())

        assertEquals(ChatModelResult.Reply("hello there"), result)
    }

    @Test
    fun `a tool_calls choice is parsed as ToolCalls`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"choices":[{"message":{"role":"assistant","tool_calls":[
                    {"id":"call1","type":"function","function":{"name":"current_time","arguments":"{}"}}
                ]}}]}""",
            ),
        )
        val model = modelAgainst(server)

        val result = model.complete(aMessage, listOf(CurrentTimeTool())) as ChatModelResult.ToolCalls

        assertEquals(1, result.calls.size)
        assertEquals("current_time", result.calls[0].function.name)
    }

    @Test
    fun `an HTTP error response surfaces the API's error message`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(401).setBody("""{"error": {"message": "Incorrect API key provided"}}"""),
        )
        val model = modelAgainst(server)

        val result = model.complete(aMessage, emptyList())

        assertTrue(result is ChatModelResult.NetworkError)
        assertTrue((result as ChatModelResult.NetworkError).message.contains("Incorrect API key provided"))
    }

    @Test
    fun `a slow response times out`() = runTest {
        server.enqueue(MockResponse().setBody("""{"choices":[]}""").setBodyDelay(2, TimeUnit.SECONDS))
        val shortTimeoutClient = OkHttpClient.Builder().readTimeout(100, TimeUnit.MILLISECONDS).build()
        val model = modelAgainst(server, shortTimeoutClient)

        val result = model.complete(aMessage, emptyList())

        assertEquals(ChatModelResult.Timeout, result)
    }

    @Test
    fun `server unavailable is a network error, not a timeout`() = runTest {
        val deadServer = MockWebServer()
        deadServer.start()
        val url = deadServer.url("/v1/chat/completions").toString()
        deadServer.shutdown()
        val model = OpenAiChatModel(apiKey = { "test-key" }, baseUrl = url)

        val result = model.complete(aMessage, emptyList())

        assertTrue(result is ChatModelResult.NetworkError)
    }
}
