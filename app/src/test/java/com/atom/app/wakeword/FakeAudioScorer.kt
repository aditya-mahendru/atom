package com.atom.app.wakeword

/** A test double: returns a pre-programmed sequence of scores, one per [process] call. */
class FakeAudioScorer(private val scores: List<Float?>) : AudioScorer {
    override var threshold: Float = 0.5f
    private var index = 0

    override fun process(frame: ShortArray): Float? {
        if (index >= scores.size) return null
        return scores[index++]
    }
}
