package com.atom.app.timers

/**
 * The sentence [RingingService] announces on a loop. A plain "Your $name $kindLabel is done"
 * reads as "Your timer timer is done" whenever [name] is itself just the kind (the model's own
 * default when the user never gave the timer/alarm a specific name), so the kind is only
 * appended when [name] doesn't already say it.
 */
fun announcementText(name: String, kindLabel: String): String {
    val label = if (name.trim().equals(kindLabel, ignoreCase = true)) name else "$name $kindLabel"
    return "Your $label is done."
}
