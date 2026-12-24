package com.atom.app.music

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val KEY_ALIAS = "atom_spotify_tokens"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_TAG_LENGTH_BITS = 128
private const val PREFS_NAME = "atom_spotify_tokens"
private const val PREF_ACCESS_TOKEN = "access_token"
private const val PREF_REFRESH_TOKEN = "refresh_token"
private const val PREF_EXPIRES_AT = "expires_at_epoch_ms"

/** What [SpotifyMusicController] needs from token storage - kept separate from the concrete,
 * Keystore-backed [SpotifyTokenStore] so tests can swap in a plain in-memory fake, the same way
 * [com.atom.app.speech.SpeechToText] lets [com.atom.app.speech.WhisperSpeechToText] have a fake
 * test double instead of every caller needing real network/hardware access. */
interface TokenStorage {
    var tokens: SpotifyTokens?
}

/**
 * [SpotifyTokens], encrypted at rest the same way as [com.atom.app.secrets.ApiKeyStore] - a
 * separate Keystore key/pref file rather than reusing ApiKeyStore's, since these are a different
 * kind of secret (short-lived, refreshable, tied to a specific Spotify account sign-in) with their
 * own lifecycle: cleared on sign-out, rewritten on every refresh, not just entered once.
 */
class SpotifyTokenStore(context: Context) : TokenStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override var tokens: SpotifyTokens?
        get() {
            val access = prefs.getString(PREF_ACCESS_TOKEN, null)?.let { decrypt(it) } ?: return null
            val refresh = prefs.getString(PREF_REFRESH_TOKEN, null)?.let { decrypt(it) } ?: return null
            val expiresAt = prefs.getLong(PREF_EXPIRES_AT, -1).takeIf { it >= 0 } ?: return null
            return SpotifyTokens(access, refresh, expiresAt)
        }
        set(value) = prefs.edit {
            if (value == null) {
                remove(PREF_ACCESS_TOKEN)
                remove(PREF_REFRESH_TOKEN)
                remove(PREF_EXPIRES_AT)
            } else {
                putString(PREF_ACCESS_TOKEN, encrypt(value.accessToken))
                putString(PREF_REFRESH_TOKEN, encrypt(value.refreshToken))
                putLong(PREF_EXPIRES_AT, value.expiresAtEpochMs)
            }
        }

    /** Drops everything, so the music screen/agent tools treat the account as signed out again. */
    fun clear() {
        tokens = null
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
        val encoder = Base64.getEncoder()
        return encoder.encodeToString(cipher.iv) + ":" + encoder.encodeToString(ciphertext)
    }

    private fun decrypt(stored: String): String {
        val (ivPart, ciphertextPart) = stored.split(":", limit = 2)
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(ivPart)
        val ciphertext = decoder.decode(ciphertextPart)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        }
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}
