package com.atom.app.secrets

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Needs a real device/emulator: AndroidKeyStore isn't available to plain JVM unit tests.
 */
@RunWith(AndroidJUnit4::class)
class ApiKeyStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefsName = "atom_secrets"

    @After
    fun clearStoredKey() {
        ApiKeyStore(context).whisperApiKey = null
    }

    @Test
    fun roundTripsAKeyThroughEncryption() {
        val store = ApiKeyStore(context)

        store.whisperApiKey = "sk-test-12345"

        assertEquals("sk-test-12345", store.whisperApiKey)
    }

    @Test
    fun theValueOnDiskIsNotThePlaintextKey() {
        val store = ApiKeyStore(context)
        store.whisperApiKey = "sk-super-secret-value"

        val rawStoredValue = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getString("whisper_api_key", null)

        assertNotEquals(null, rawStoredValue)
        assertNotEquals("sk-super-secret-value", rawStoredValue)
        assertEquals(false, rawStoredValue!!.contains("sk-super-secret-value"))
    }

    @Test
    fun settingNullRemovesTheStoredKey() {
        val store = ApiKeyStore(context)
        store.whisperApiKey = "sk-temporary"

        store.whisperApiKey = null

        assertNull(store.whisperApiKey)
    }

    @Test
    fun overwritingReplacesThePreviousValue() {
        val store = ApiKeyStore(context)
        store.whisperApiKey = "sk-first"
        store.whisperApiKey = "sk-second"

        assertEquals("sk-second", store.whisperApiKey)
    }

    @Test
    fun gettingAValueWhenNothingWasEverStoredReturnsNull() {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit { clear() }

        assertNull(ApiKeyStore(context).whisperApiKey)
    }
}
