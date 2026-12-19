package com.atom.app.speech

/** A test double: returns a pre-programmed result without any network call. */
class FakeSpeechToText(private val result: TranscriptionResult = TranscriptionResult.Success("test")) : SpeechToText {
    var lastAudio: ShortArray? = null
        private set
    var callCount = 0
        private set

    override suspend fun transcribe(audio: ShortArray, sampleRateHz: Int): TranscriptionResult {
        lastAudio = audio
        callCount++
        return result
    }
}
