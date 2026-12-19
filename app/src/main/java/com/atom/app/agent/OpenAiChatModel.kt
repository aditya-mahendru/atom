package com.atom.app.agent

import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val MODEL_NAME = "gpt-6-luna"

@Serializable
private data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val tools: List<ToolSpec>? = null,
    // gpt-6-luna rejects function tools on /v1/chat/completions unless reasoning_effort is
    // "none" ("Function tools with reasoning_effort are not supported... set reasoning_effort
    // to 'none'" - confirmed against the real API). Sent on every request, not just tool calls,
    // so a plain reply and a tool-calling turn behave identically. No default value here
    // deliberately: encodeDefaults would have to be turned on for the whole Json instance to send
    // it, which also starts emitting every other optional field as an explicit null
    // ("tools": null, "content": null, ...) instead of omitting it - always passed explicitly
    // at the call site instead.
    @SerialName("reasoning_effort") val reasoningEffort: String,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class ToolSpec(@EncodeDefault val type: String = "function", val function: FunctionSpec)

@Serializable
private data class FunctionSpec(val name: String, val description: String, val parameters: JsonObject)

@Serializable
private data class ChatCompletionResponse(val choices: List<Choice> = emptyList())

@Serializable
private data class Choice(val message: ChatMessage = ChatMessage(role = "assistant"))

@Serializable
private data class ChatErrorEnvelope(val error: ChatError? = null)

@Serializable
private data class ChatError(@SerialName("message") val message: String = "")

/**
 * Calls OpenAI's chat-completions API (`/v1/chat/completions`) with model `gpt-6-luna` - the
 * cheapest current OpenAI chat model ($0.10 / $0.50 per million input/output tokens), chosen over
 * Claude since Aditya wanted to stay inside the OpenAI account he already set up for Whisper, and
 * over the Pixel's on-device Tensor chip since a capable enough on-device LLM isn't realistic yet.
 * The API key comes from the same [com.atom.app.secrets.ApiKeyStore.openAiApiKey] Whisper uses -
 * it's one OpenAI account key, not two.
 */
class OpenAiChatModel(
    private val apiKey: () -> String?,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = "https://api.openai.com/v1/chat/completions",
) : ChatModel {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun complete(messages: List<ChatMessage>, tools: List<Tool>): ChatModelResult =
        withContext(Dispatchers.IO) {
            try {
                val key = apiKey() ?: return@withContext ChatModelResult.NetworkError("no API key configured")
                val requestBody = ChatCompletionRequest(
                    model = MODEL_NAME,
                    messages = messages,
                    tools = tools.map { it.toSpec() }.ifEmpty { null },
                    reasoningEffort = "none",
                )
                val request = Request.Builder()
                    .url(baseUrl)
                    .addHeader("Authorization", "Bearer $key")
                    .post(json.encodeToString(ChatCompletionRequest.serializer(), requestBody).toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    val responseBody = response.body.string()
                    if (!response.isSuccessful) {
                        ChatModelResult.NetworkError("HTTP ${response.code}: ${errorMessage(responseBody)}")
                    } else {
                        toResult(json.decodeFromString(ChatCompletionResponse.serializer(), responseBody))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketTimeoutException) {
                ChatModelResult.Timeout
            } catch (e: Exception) {
                ChatModelResult.NetworkError(e.message ?: e::class.simpleName ?: "chat completion failed")
            }
        }

    private fun toResult(response: ChatCompletionResponse): ChatModelResult {
        val message = response.choices.firstOrNull()?.message
            ?: return ChatModelResult.NetworkError("empty response")
        val calls = message.toolCalls
        return if (!calls.isNullOrEmpty()) ChatModelResult.ToolCalls(calls) else ChatModelResult.Reply(message.content.orEmpty())
    }

    private fun Tool.toSpec() = ToolSpec(function = FunctionSpec(name, description, parametersSchema))

    private fun errorMessage(body: String): String =
        try {
            json.decodeFromString(ChatErrorEnvelope.serializer(), body).error?.message?.ifBlank { body } ?: body
        } catch (e: Exception) {
            body
        }
}
