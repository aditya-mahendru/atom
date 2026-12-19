package com.atom.app.timers

private val TRAILING_PUNCTUATION = Regex("[.!?]+$")

/**
 * True if [text] is just the word "stop" (trailing punctuation and surrounding whitespace
 * ignored) - the one phrase [com.atom.app.audio.CaptureService] recognizes without a call to the
 * LLM, so silencing a ringing timer isn't slowed down by a network round trip.
 */
fun isStopCommand(text: String): Boolean =
    text.trim().replace(TRAILING_PUNCTUATION, "").trim().equals("stop", ignoreCase = true)
