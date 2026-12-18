package com.atom.app.wakeword

import android.content.Context
import androidx.core.content.edit

private const val PREFS_NAME = "wakeword_settings"
private const val KEY_THRESHOLD = "threshold"

const val DEFAULT_WAKE_WORD_THRESHOLD = 0.5f

/** Pulled out so it's unit-testable without a Context; [WakeWordSettings] itself needs a real device/Robolectric. */
internal fun validateThreshold(value: Float) {
    require(value in 0f..1f) { "threshold must be between 0 and 1, was $value" }
}

/** Persists the configurable detection threshold across app restarts. Not a secret, so plain (unencrypted) prefs. */
class WakeWordSettings(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var threshold: Float
        get() = prefs.getFloat(KEY_THRESHOLD, DEFAULT_WAKE_WORD_THRESHOLD)
        set(value) {
            validateThreshold(value)
            prefs.edit { putFloat(KEY_THRESHOLD, value) }
        }
}
