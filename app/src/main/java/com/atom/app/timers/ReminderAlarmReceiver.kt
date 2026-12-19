package com.atom.app.timers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log

private const val TAG = "AtomTimers"
private const val WAKE_LOCK_TAG = "atom:reminder-ringing"
private const val WAKE_LOCK_TIMEOUT_MS = 15_000L

/**
 * What `AlarmManager.setAlarmClock` actually fires into. Holds a brief wake lock since the screen
 * is normally off when a timer rings (that's the whole point) - without it, there's a window
 * between this receiver waking the CPU and [RingingService] actually starting where the device
 * could fall back asleep before the foreground service (and its own audio playback) takes over
 * keeping it awake.
 */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = ReminderScheduler.idFrom(intent) ?: return
        val manager = ReminderManager(ReminderStore(context), ReminderScheduler(context))
        val reminder = manager.find(id)
        if (reminder == null) {
            Log.w(TAG, "Alarm fired for an unknown reminder id - already cancelled?")
            return
        }

        // Held with a timeout, deliberately not released explicitly: startForegroundService()
        // only queues the start - it returns well before RingingService.onStartCommand() actually
        // runs on the main looper, so there's no "it's started now" moment to release at. The
        // timeout bridges the gap until the service's own foreground status and active audio
        // playback take over keeping the device awake.
        context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .acquire(WAKE_LOCK_TIMEOUT_MS)

        context.startForegroundService(
            Intent(context, RingingService::class.java)
                .putExtra(RingingService.EXTRA_ID, reminder.id)
                .putExtra(RingingService.EXTRA_NAME, reminder.name)
                .putExtra(RingingService.EXTRA_KIND, reminder.kind.name),
        )
    }
}
