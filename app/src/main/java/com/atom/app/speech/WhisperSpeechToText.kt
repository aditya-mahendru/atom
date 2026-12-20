package com.atom.app.speech

import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
private data class WhisperTranscriptionResponse(val text: String = "")

@Serializable
private data class WhisperErrorEnvelope(val error: WhisperError? = null)

@Serializable
private data class WhisperError(@SerialName("message") val message: String = "")

private const val SILENCE_RMS_THRESHOLD = 50.0

/**
 * Calls OpenAI's Whisper API (`/v1/audio/transcriptions`, model `whisper-1`). The API key comes
 * from a lambda rather than a plain value, so it's read fresh from [com.atom.app.secrets.ApiKeyStore]
 * each call instead of captured once at construction time.
 */
class WhisperSpeechToText(
    private val apiKey: () -> String?,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = "https://api.openai.com/v1/audio/transcriptions",
) : SpeechToText {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribe(audio: ShortArray, sampleRateHz: Int): TranscriptionResult {
        if (audio.isEmpty() || isEffectivelySilent(audio)) return TranscriptionResult.Silence

        // Everything below - reading the key (which can throw: a corrupt stored value, or a
        // Keystore entry that's gone), encoding, the request, and parsing the response (a 2xx
        // with an unexpected body - empty, a captive-portal HTML page, truncated JSON - throws
        // SerializationException) - is wrapped in one try, so none of it can escape uncaught and
        // kill the wake-word detection coroutine it runs inside.
        return withContext(Dispatchers.IO) {
            try {
                val key = apiKey() ?: return@withContext TranscriptionResult.NetworkError("no API key configured")
                val wav = WavEncoder.encode(audio, sampleRateHz)
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("model", "whisper-1")
                    // Without this, Whisper auto-detects the spoken language from the clip alone -
                    // a short command plus a little background noise is often enough for it to
                    // misdetect, and everything downstream (the LLM reply, then the TTS voicing
                    // it) follows whatever language it guessed. Pinned to English since that's
                    // the only language this agent is meant to be used in.
                    .addFormDataPart("language", "en")
                    .addFormDataPart("file", "audio.wav", wav.toRequestBody("audio/wav".toMediaType()))
                    .build()
                val request = Request.Builder()
                    .url(baseUrl)
                    .addHeader("Authorization", "Bearer $key")
                    .post(body)
                    .build()

                client.newCall(request).execute().use { response ->
                    val responseBody = response.body.string()
                    if (!response.isSuccessful) {
                        TranscriptionResult.NetworkError("HTTP ${response.code}: ${errorMessage(responseBody)}")
                    } else {
                        val text = json.decodeFromString<WhisperTranscriptionResponse>(responseBody).text.trim()
                        if (text.isEmpty()) TranscriptionResult.Silence else TranscriptionResult.Success(text)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketTimeoutException) {
                TranscriptionResult.Timeout
            } catch (e: Exception) {
                TranscriptionResult.NetworkError(e.message ?: e::class.simpleName ?: "transcription failed")
            }
        }
    }

    private fun errorMessage(body: String): String =
        try {
            json.decodeFromString<WhisperErrorEnvelope>(body).error?.message?.ifBlank { body } ?: body
        } catch (e: Exception) {
            body
        }

    private fun isEffectivelySilent(audio: ShortArray): Boolean {
        var sumSquares = 0.0
        for (s in audio) sumSquares += s.toDouble() * s.toDouble()
        val rms = sqrt(sumSquares / audio.size)
        return rms < SILENCE_RMS_THRESHOLD
    }
}
