package com.atom.app.tts

/** Tries [primary] first; only calls [fallback] if that returns false. Plain Kotlin, no Android
 * dependency, so it's unit-testable against two fakes. */
class FallbackTextToSpeech(
    private val primary: TextToSpeech,
    private val fallback: TextToSpeech,
) : TextToSpeech {
    override suspend fun speak(text: String): Boolean = primary.speak(text) || fallback.speak(text)
}
