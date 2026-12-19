package com.atom.app.tts

import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val TAG = "AtomTTS"
private const val MODEL_NAME = "tts-1"
private const val VOICE = "alloy"

@Serializable
private data class SpeechRequest(val model: String, val input: String, val voice: String)

/**
 * Calls OpenAI's text-to-speech API (`/v1/audio/speech`) with model `tts-1` - the cheapest current
 * OpenAI TTS tier, consistent with the one OpenAI account already used for Whisper and the chat
 * agent (same [com.atom.app.secrets.ApiKeyStore.openAiApiKey]). The response body is raw MP3
 * bytes, not JSON - [play] is injected so this class's network/parsing logic stays plain-JVM
 * testable; the real playback (`playMp3`, Android `MediaPlayer`-backed) is wired in by the caller.
 */
class OpenAiTextToSpeech(
    private val apiKey: () -> String?,
    private val play: suspend (ByteArray) -> Boolean,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = "https://api.openai.com/v1/audio/speech",
) : TextToSpeech {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun speak(text: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val key = apiKey() ?: return@withContext false
            val request = Request.Builder()
                .url(baseUrl)
                .addHeader("Authorization", "Bearer $key")
                .post(
                    json.encodeToString(SpeechRequest.serializer(), SpeechRequest(MODEL_NAME, text, VOICE))
                        .toRequestBody("application/json".toMediaType()),
                )
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    // Status code only, never the response body: OpenAI's own error messages can
                    // echo a masked fragment of the API key (same reason TranscriptionResult's
                    // NetworkError message is never logged as-is - see CLAUDE.md).
                    Log.w(TAG, "Cloud TTS failed: HTTP ${response.code}")
                    false
                } else {
                    play(response.body.bytes())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cloud TTS failed: ${e::class.simpleName}")
            false
        }
    }
}
