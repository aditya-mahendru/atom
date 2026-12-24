package com.atom.app.music

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

private const val PREFS_NAME = "spotify_pending_login"
private const val KEY_VERIFIER = "verifier"
private const val KEY_STATE = "state"

data class PendingLogin(val verifier: String, val state: String)

/**
 * Holds the PKCE verifier and CSRF state between starting a Spotify login (in the system browser)
 * and the app getting control back at the redirect - plain prefs, not encrypted: a code verifier
 * is a single-use nonce only valid for the few minutes a login takes, not a standing secret like
 * the tokens it's traded in for. Takes [SharedPreferences] directly (with a [Context]-based
 * convenience constructor for real use), the same way [com.atom.app.timers.ReminderStore] does,
 * so the store/consume logic is unit-testable against a fake.
 */
class PendingSpotifyLogin(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    fun store(verifier: String, state: String) {
        prefs.edit {
            putString(KEY_VERIFIER, verifier)
            putString(KEY_STATE, state)
        }
    }

    /** Reads and clears in one step - a login attempt is only ever redeemed once. */
    fun consume(): PendingLogin? {
        val verifier = prefs.getString(KEY_VERIFIER, null)
        val state = prefs.getString(KEY_STATE, null)
        prefs.edit { clear() }
        return if (verifier != null && state != null) PendingLogin(verifier, state) else null
    }
}
