package com.atom.app.music

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** The scopes this app needs: read what's playing, and control play/pause/skip/seek. */
const val SPOTIFY_SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing"

private const val AUTHORIZE_URL = "https://accounts.spotify.com/authorize"
private val CODE_VERIFIER_CHARS = ('A'..'Z') + ('a'..'z') + ('0'..'9') + listOf('-', '.', '_', '~')

/**
 * Spotify's Authorization Code flow with PKCE - no client secret involved, since a secret baked
 * into an APK isn't actually secret. Pure/testable except [SecureRandom] itself: the verifier,
 * challenge and URL-building are plain string/hash logic, not network calls.
 */
object SpotifyAuth {
    /** A random code verifier, per RFC 7636 section 4.1: 43-128 characters from [A-Za-z0-9-._~]. */
    fun generateCodeVerifier(random: SecureRandom = SecureRandom()): String =
        (1..128).map { CODE_VERIFIER_CHARS[random.nextInt(CODE_VERIFIER_CHARS.size)] }.joinToString("")

    /** BASE64URL(SHA256(verifier)), no padding - RFC 7636 section 4.2's S256 method. Uses java.util.Base64
     * (not android.util.Base64): this project's JVM unit tests make every android.util.* method
     * return a default/no-op value, which would silently break this encoding. */
    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun authorizationUrl(clientId: String, redirectUri: String, codeVerifier: String, state: String): String {
        val challenge = codeChallenge(codeVerifier)
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        return "$AUTHORIZE_URL?response_type=code" +
            "&client_id=${enc(clientId)}" +
            "&scope=${enc(SPOTIFY_SCOPES)}" +
            "&redirect_uri=${enc(redirectUri)}" +
            "&code_challenge_method=S256" +
            "&code_challenge=${enc(challenge)}" +
            "&state=${enc(state)}"
    }
}
