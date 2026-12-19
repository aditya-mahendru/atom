package com.atom.app.tts

/** Records every sentence passed to [speak] instead of playing anything. */
class FakeTextToSpeech(private val succeeds: Boolean = true) : TextToSpeech {
    val spoken = mutableListOf<String>()

    override suspend fun speak(text: String): Boolean {
        spoken.add(text)
        return succeeds
    }
}
