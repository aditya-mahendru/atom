package com.atom.app.timers

/**
 * The OS-scheduling boundary [ReminderManager] depends on, kept separate from the concrete
 * [ReminderScheduler] implementation - same reasoning as [com.atom.app.audio.AudioSource] for
 * [com.atom.app.audio.CaptureController]: it's not network/cloud, but it's still "the outside
 * world" from this app's point of view, and [ReminderManager]'s own coordination logic (create
 * persists *and* schedules; cancel removes *and* un-schedules; a restart re-schedules everything
 * still persisted) is worth unit-testing without a real `Context`/`AlarmManager`.
 */
interface AlarmScheduler {
    /** Returns false (schedules nothing) if the exact-alarm permission isn't granted - a timer
     * that silently never fires would be worse than one that's refused outright. */
    fun schedule(reminder: Reminder): Boolean

    fun cancel(id: String)
}
