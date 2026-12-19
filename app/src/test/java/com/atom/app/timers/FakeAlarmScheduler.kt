package com.atom.app.timers

/** Records every schedule/cancel call instead of touching a real AlarmManager. [schedulingAllowed]
 * simulates the exact-alarm permission being denied, without a real Context. */
class FakeAlarmScheduler(private val schedulingAllowed: Boolean = true) : AlarmScheduler {
    val scheduled = mutableListOf<Reminder>()
    val cancelledIds = mutableListOf<String>()

    override fun schedule(reminder: Reminder): Boolean {
        if (!schedulingAllowed) return false
        scheduled.add(reminder)
        return true
    }

    override fun cancel(id: String) {
        cancelledIds.add(id)
    }
}
