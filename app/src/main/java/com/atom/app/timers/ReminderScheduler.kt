package com.atom.app.timers

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import com.atom.app.MainActivity

private const val TAG = "AtomTimers"
private const val EXTRA_ID = "reminder_id"

/**
 * Wraps [AlarmManager.setAlarmClock] - the scheduling API meant for apps that need a reliable
 * wake-up at a specific time (an alarm-clock app, which a timer/alarm feature genuinely is), as
 * opposed to [AlarmManager.setExactAndAllowWhileIdle] for one-off background work. Still needs
 * `SCHEDULE_EXACT_ALARM` declared in the manifest (Android 12+). A registered alarm survives this
 * app's process dying and restarting on its own, at the OS level - [ReminderStore] only needs to
 * survive the restart for "list"/"cancel" to still work, not for the alarm to still fire.
 */
class ReminderScheduler(private val context: Context) : AlarmScheduler {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    override fun schedule(reminder: Reminder): Boolean {
        // canScheduleExactAlarms() only exists from API 31 on; below that, exact alarms were
        // always allowed, no special-access toggle involved.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            Log.w(TAG, "Cannot schedule \"${reminder.name}\": exact-alarm permission not granted")
            return false
        }
        val showIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.setAlarmClock(
            AlarmManager.AlarmClockInfo(reminder.fireAtEpochMillis, showIntent),
            pendingIntentFor(reminder.id),
        )
        return true
    }

    override fun cancel(id: String) {
        alarmManager.cancel(pendingIntentFor(id))
    }

    // Extras aren't part of Intent.filterEquals, so identifying the PendingIntent by id.hashCode()
    // as the request code risks two different UUIDs colliding on the same 32-bit hash and
    // silently overwriting (FLAG_UPDATE_CURRENT) or cancelling each other's alarm. Putting the id
    // in the Intent's data URI instead makes identity an exact string match - no collision space.
    private fun pendingIntentFor(id: String): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java)
            .setData("atom-reminder://$id".toUri())
            .putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        fun idFrom(intent: Intent): String? = intent.getStringExtra(EXTRA_ID)
    }
}
