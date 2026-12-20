package com.atom.app.display

import java.time.Duration

/**
 * "in 12 min" / "in 1 h 15 min" - matches `design/atom-display-prototype.html`'s own phrasing for
 * the next event's countdown. Never "in 0 min": anything under a minute away still rounds up to
 * one, same as the prototype's `Math.max(1, ...)`.
 */
fun countdownText(until: Duration): String {
    val minutes = maxOf(1L, Math.round(until.toMillis() / 60_000.0))
    return if (minutes < 60) {
        "in $minutes min"
    } else {
        "in ${minutes / 60} h ${minutes % 60} min"
    }
}
