package com.atom.app.tts

/**
 * Synthesizes and plays text aloud. One cloud implementation ([OpenAiTextToSpeech]) and an
 * on-device fallback ([AndroidTextToSpeech]), combined by [FallbackTextToSpeech] - matching the
 * interface+fake+cloud-impl convention [com.atom.app.speech.SpeechToText] and
 * [com.atom.app.agent.LlmAgent] already use.
 */
interface TextToSpeech {
    /** Suspends until [text] has finished playing. Returns false on any failure (network,
     * synthesis, playback) instead of throwing, so a caller can fall back without inspecting an
     * exception - see [FallbackTextToSpeech]. */
    suspend fun speak(text: String): Boolean
}

private val SENTENCE_BOUNDARY = Regex("(?<=[.!?])\\s+")

/** Splits [text] on sentence-ending punctuation. */
fun splitIntoSentences(text: String): List<String> =
    text.trim().split(SENTENCE_BOUNDARY).filter { it.isNotBlank() }

/**
 * Speaks [text] one sentence at a time instead of as one request, so playback of the first
 * sentence starts as soon as it's synthesized rather than waiting for the whole reply.
 */
suspend fun TextToSpeech.speakSentences(text: String): Boolean {
    var allSucceeded = true
    for (sentence in splitIntoSentences(text)) {
        if (!speak(sentence)) allSucceeded = false
    }
    return allSucceeded
}
