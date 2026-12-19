package com.atom.app.timers

import kotlinx.serialization.Serializable

enum class ReminderKind { TIMER, ALARM }

/** A named timer or alarm, one-shot: it's removed once it fires (see [ReminderManager.consume]). */
@Serializable
data class Reminder(
    val id: String,
    val name: String,
    val kind: ReminderKind,
    val fireAtEpochMillis: Long,
)
