package com.atom.app.secrets

import android.content.Context
import android.util.Base64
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
        ApiKeyStore(context).openAiApiKey = null
    }

    @Test
    fun roundTripsAKeyThroughEncryption() {
        val store = ApiKeyStore(context)

        store.openAiApiKey = "sk-test-12345"

        assertEquals("sk-test-12345", store.openAiApiKey)
    }

    @Test
    fun theValueOnDiskIsNotThePlaintextKey() {
        val store = ApiKeyStore(context)
        store.openAiApiKey = "sk-super-secret-value"

        val rawStoredValue = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getString("whisper_api_key", null)

        assertNotEquals(null, rawStoredValue)
        assertNotEquals("sk-super-secret-value", rawStoredValue)
        assertEquals(false, rawStoredValue!!.contains("sk-super-secret-value"))
    }

    @Test
    fun settingNullRemovesTheStoredKey() {
        val store = ApiKeyStore(context)
        store.openAiApiKey = "sk-temporary"

        store.openAiApiKey = null

        assertNull(store.openAiApiKey)
    }

    @Test
    fun overwritingReplacesThePreviousValue() {
        val store = ApiKeyStore(context)
        store.openAiApiKey = "sk-first"
        store.openAiApiKey = "sk-second"

        assertEquals("sk-second", store.openAiApiKey)
    }

    @Test
    fun gettingAValueWhenNothingWasEverStoredReturnsNull() {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit { clear() }

        assertNull(ApiKeyStore(context).openAiApiKey)
    }

    @Test
    fun corruptedCiphertextReturnsNullInsteadOfCrashing() {
        val store = ApiKeyStore(context)
        store.openAiApiKey = "sk-will-be-corrupted"
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val (ivPart, ciphertextPart) = prefs.getString("whisper_api_key", null)!!.split(":", limit = 2)
        val corruptedCiphertext = Base64.decode(ciphertextPart, Base64.NO_WRAP).also { it[0] = it[0].inc() }

        prefs.edit { putString("whisper_api_key", ivPart + ":" + Base64.encodeToString(corruptedCiphertext, Base64.NO_WRAP)) }

        assertNull(store.openAiApiKey)
    }

    @Test
    fun malformedStoredValueMissingTheSeparatorReturnsNullInsteadOfCrashing() {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit { putString("whisper_api_key", "not-a-valid-stored-value") }

        assertNull(ApiKeyStore(context).openAiApiKey)
    }
}
