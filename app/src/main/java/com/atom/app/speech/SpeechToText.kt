package com.atom.app.speech

/** What came back from trying to transcribe a clip - silence, timeouts and network errors are
 * each their own case so callers don't have to parse an exception message to react differently. */
sealed interface TranscriptionResult {
    data class Success(val text: String) : TranscriptionResult
    data object Silence : TranscriptionResult
    data object Timeout : TranscriptionResult
    data class NetworkError(val message: String) : TranscriptionResult
}

/**
 * A summary safe to put in logs: the real [TranscriptionResult.toString] includes the user's
 * spoken text verbatim, and [TranscriptionResult.NetworkError]'s message can echo a masked
 * fragment of the API key (that's how OpenAI reports a bad key).
 */
fun TranscriptionResult.logSafeSummary(): String = when (this) {
    is TranscriptionResult.Success -> "Success(${text.length} chars)"
    TranscriptionResult.Silence -> "Silence"
    TranscriptionResult.Timeout -> "Timeout"
    is TranscriptionResult.NetworkError -> "NetworkError"
}

interface SpeechToText {
    /** [audio] is mono PCM16 at [sampleRateHz]. */
    suspend fun transcribe(audio: ShortArray, sampleRateHz: Int): TranscriptionResult
}
