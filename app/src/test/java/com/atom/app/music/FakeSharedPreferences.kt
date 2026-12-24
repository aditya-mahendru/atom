package com.atom.app.music

import android.content.SharedPreferences

/** A minimal in-memory [SharedPreferences] - just enough for [PendingSpotifyLogin]'s tests
 * (string values only, no listeners), so its store/consume logic can be unit-tested without a
 * device. Mirrors com.atom.app.timers.FakeSharedPreferences's own shape for the same reason. */
class FakeSharedPreferences : SharedPreferences {
    private val values = mutableMapOf<String, String>()

    override fun getString(key: String?, defValue: String?): String? = values[key] ?: defValue

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getInt(key: String?, defValue: Int) = throw UnsupportedOperationException()

    override fun getLong(key: String?, defValue: Long) = throw UnsupportedOperationException()

    override fun getFloat(key: String?, defValue: Float) = throw UnsupportedOperationException()

    override fun getBoolean(key: String?, defValue: Boolean) = throw UnsupportedOperationException()

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        throw UnsupportedOperationException()

    override fun contains(key: String?): Boolean = values.containsKey(key)

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = FakeEditor()

    private inner class FakeEditor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, String?>()
        private var shouldClear = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            if (key != null) pending[key] = value
            return this
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor =
            throw UnsupportedOperationException()

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = throw UnsupportedOperationException()

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = throw UnsupportedOperationException()

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = throw UnsupportedOperationException()

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = throw UnsupportedOperationException()

        override fun remove(key: String?): SharedPreferences.Editor {
            if (key != null) pending[key] = null
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            shouldClear = true
            return this
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            if (shouldClear) values.clear()
            pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
        }
    }
}
