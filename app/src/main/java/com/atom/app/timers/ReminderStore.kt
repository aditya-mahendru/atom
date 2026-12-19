package com.atom.app.timers

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import kotlinx.serialization.json.Json

private const val TAG = "AtomTimers"
private const val PREFS_NAME = "atom_reminders"
private const val KEY_REMINDERS = "reminders"

/**
 * Persists reminder metadata (name, kind, fire time) as one JSON-encoded list in
 * SharedPreferences - plain, unencrypted (unlike [com.atom.app.secrets.ApiKeyStore]: nothing here
 * is a secret). This is what makes "list" and "cancel" still work after an app restart;
 * [AlarmManager][android.app.AlarmManager] itself already survives a process restart on its own
 * for *firing* - see [ReminderScheduler].
 *
 * Takes [SharedPreferences] directly (with a [Context]-based convenience constructor for real
 * use) rather than only a [Context], so the actual list/JSON logic is unit-testable against a
 * fake [SharedPreferences] - unlike `ApiKeyStore`, there's no AndroidKeyStore crypto here forcing
 * a real device either way.
 */
class ReminderStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    private val json = Json { ignoreUnknownKeys = true }

    // Treats unreadable stored JSON (a future schema change, a partial write) as "no reminders"
    // rather than throwing - every caller (rescheduleAll() on service start, the receiver, every
    // tool) would otherwise crash on a corrupt value that was never their own doing.
    fun all(): List<Reminder> {
        val stored = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<Reminder>>(stored)
        } catch (e: Exception) {
            Log.w(TAG, "Stored reminder list is unreadable (${e::class.simpleName}) - treating as empty")
            emptyList()
        }
    }

    fun add(reminder: Reminder) = saveAll(all() + reminder)

    fun remove(id: String) = saveAll(all().filterNot { it.id == id })

    private fun saveAll(reminders: List<Reminder>) = prefs.edit {
        putString(KEY_REMINDERS, json.encodeToString(reminders))
    }
}
