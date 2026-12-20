package com.atom.app.display

import java.time.LocalTime

private val NIGHT_START: LocalTime = LocalTime.of(22, 0)
private val NIGHT_END: LocalTime = LocalTime.of(6, 0)
private const val NIGHT_ALPHA = 0.35f
private const val DAY_ALPHA = 1f

/**
 * How bright the display should render at [time] - dimmed overnight (22:00-06:00) so a smart
 * display left on all night isn't glaring in a dark room. Not something the prototype models (it
 * has no notion of a real clock showing in a real bedroom at 3am) - this project's own addition.
 */
fun displayAlphaAt(time: LocalTime): Float = if (isNight(time)) NIGHT_ALPHA else DAY_ALPHA

// Night spans midnight, so it's "at or after 22:00, OR before 06:00" - a plain range check
// wouldn't work since NIGHT_START > NIGHT_END here.
private fun isNight(time: LocalTime): Boolean = time >= NIGHT_START || time < NIGHT_END
