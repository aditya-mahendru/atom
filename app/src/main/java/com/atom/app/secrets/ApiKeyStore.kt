package com.atom.app.secrets

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val KEY_ALIAS = "atom_api_keys"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_TAG_LENGTH_BITS = 128
private const val PREFS_NAME = "atom_secrets"
// The stored pref key name stays "whisper_api_key" even though this now also holds the key used
// for the LLM agent - it's the same OpenAI key, and renaming the stored name would make whatever
// key is already saved on the phone unreadable after this update (Kotlin property name below is
// the current, accurate one; only the on-disk key name is frozen for backward compatibility).
private const val PREF_OPENAI_KEY = "whisper_api_key"
private const val LOG_TAG = "ApiKeyStore"

/**
 * API keys, encrypted at rest with an AES-256-GCM key held in the Android Keystore - the key
 * material itself never leaves the secure hardware/TEE, and never the repo, the APK, or the logs
 * (see CLAUDE.md). Talks to AndroidKeyStore/Cipher directly rather than
 * androidx.security:security-crypto, which deprecated its EncryptedSharedPreferences/MasterKey
 * wrapper entirely as of 1.1.0.
 *
 * No entry-point UI exists yet (no story for one in Phase 1/2), so for now this is seeded
 * directly - see the instrumented test for story 4's one live call.
 */
class ApiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** One OpenAI key, used for both Whisper transcription and the chat-completions LLM agent. */
    var openAiApiKey: String?
        get() = prefs.getString(PREF_OPENAI_KEY, null)?.let { decrypt(it) }
        // commit = true: a BroadcastReceiver's process can be frozen the instant onReceive()
        // returns, before apply()'s async write ever reaches disk (see DebugApiKeyReceiver).
        set(value) = prefs.edit(commit = true) {
            if (value == null) remove(PREF_OPENAI_KEY) else putString(PREF_OPENAI_KEY, encrypt(value))
        }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        // GCM needs its exact IV back to decrypt, so it travels alongside the ciphertext.
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ciphertext, Base64.NO_WRAP)
    }

    // Treats any crypto/parse failure (a corrupted or tampered pref value, a Keystore key
    // invalidated by a lock-screen change, a malformed stored string) the same as "no key saved
    // yet" rather than crashing CaptureService's startup, which reads this on every launch - a
    // real risk, not hypothetical, since this is a rooted device (story #13) where on-disk
    // tampering is a real threat model. Logs only the exception's class, never ciphertext or
    // plaintext.
    private fun decrypt(stored: String): String? = try {
        val (ivPart, ciphertextPart) = stored.split(":", limit = 2)
        val iv = Base64.decode(ivPart, Base64.NO_WRAP)
        val ciphertext = Base64.decode(ciphertextPart, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        }
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    } catch (e: Exception) {
        Log.w(LOG_TAG, "Failed to decrypt stored API key, treating as unset: ${e::class.simpleName}")
        null
    }
}
