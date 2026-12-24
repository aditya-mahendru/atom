package com.atom.app.music

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

private const val PREFS_NAME = "spotify_settings"
private const val KEY_CLIENT_ID = "client_id"

/** This app's own custom-scheme redirect URI for Spotify's OAuth callback - registered as this
 * exact value in the Spotify Developer Dashboard alongside the client ID below. */
const val SPOTIFY_REDIRECT_URI = "atom://spotify-callback"

/**
 * The Spotify Web API client ID - not a secret (PKCE needs none), but there's nowhere to get one
 * from yet: it comes from registering a Spotify Developer App, which needs Aditya's own Spotify
 * account and can't be done by the agent. Null here means that hasn't happened, and the Spotify
 * tools/screen stay switched off rather than offering a feature that can only fail - see
 * CLAUDE.md's story 18 section. Takes [SharedPreferences] directly (with a [Context]-based
 * convenience constructor for real use), the same way [com.atom.app.timers.ReminderStore] does,
 * so this trivial get/set is still unit-testable against a fake.
 */
class SpotifySettings(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    var clientId: String?
        get() = prefs.getString(KEY_CLIENT_ID, null)
        set(value) = prefs.edit {
            if (value == null) remove(KEY_CLIENT_ID) else putString(KEY_CLIENT_ID, value)
        }
}
