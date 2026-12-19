package com.atom.app.timers

import java.time.Clock
import java.util.UUID

/**
 * The one place that touches both [ReminderStore] and [ReminderScheduler], so a caller can never
 * update one and forget the other (schedule without persisting, or persist without actually
 * scheduling the OS-level alarm).
 */
class ReminderManager(
    private val store: ReminderStore,
    private val scheduler: AlarmScheduler,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Null if the OS-level alarm couldn't actually be scheduled (e.g. the exact-alarm permission
     * isn't granted) - deliberately not persisted in that case either, so "list" never shows a
     * timer that's silently never going to ring. */
    fun create(name: String, kind: ReminderKind, fireAtEpochMillis: Long): Reminder? {
        val reminder = Reminder(id = UUID.randomUUID().toString(), name = name, kind = kind, fireAtEpochMillis = fireAtEpochMillis)
        if (!scheduler.schedule(reminder)) return null
        store.add(reminder)
        return reminder
    }

    fun list(): List<Reminder> = store.all()

    /** Cancels by name (case-insensitive) - the first match, since timers/alarms are casually
     * named and an exact id isn't something a voice command can supply. */
    fun cancelByName(name: String): Reminder? {
        val match = store.all().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
        scheduler.cancel(match.id)
        store.remove(match.id)
        return match
    }

    /** Called once a reminder has actually fired - timers/alarms here are one-shot. */
    fun consume(id: String) {
        scheduler.cancel(id)
        store.remove(id)
    }

    fun find(id: String): Reminder? = store.all().firstOrNull { it.id == id }

    /** Re-registers every persisted reminder's OS-level alarm - call once on service start, so a
     * process restart can never leave a reminder in the store with no alarm actually scheduled. */
    fun rescheduleAll() {
        store.all().forEach { reminder ->
            when {
                // Due while this device/app was unavailable - don't fire it late and surprise
                // the user; just clean it up instead of re-arming it to ring immediately.
                reminder.fireAtEpochMillis <= clock.millis() -> store.remove(reminder.id)
                // Couldn't actually (re-)schedule it (e.g. the exact-alarm permission was
                // revoked) - don't leave it looking active in "list" when it will never ring,
                // same as create() never persisting one it couldn't schedule.
                !scheduler.schedule(reminder) -> store.remove(reminder.id)
            }
        }
    }
}
