package com.atom.app.music

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Starts, and completes, the Spotify PKCE sign-in (criterion 1) - launched with no data to kick
 * off a login in the system browser, and re-launched by the OS with the redirect once Aditya
 * finishes signing in on Spotify's own real login page, which only he can do: nothing here can
 * substitute real credentials or a human present to enter them.
 *
 * Not reachable from any UI yet - there's no settings screen for this app at all (see
 * [com.atom.app.secrets.ApiKeyStore]'s own note on the same gap), so for now this is started
 * directly: `adb shell am start -a android.intent.action.MAIN -n
 * com.atom.app/.music.SpotifyLoginActivity`.
 */
class SpotifyLoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent?.data
        if (data != null) handleRedirect(data) else startLogin()
    }

    private fun startLogin() {
        val clientId = SpotifySettings(this).clientId
        if (clientId == null) {
            toastAndFinish("No Spotify client ID configured yet - register a Spotify Developer App first")
            return
        }
        val verifier = SpotifyAuth.generateCodeVerifier()
        val state = SpotifyAuth.generateCodeVerifier()
        PendingSpotifyLogin(this).store(verifier, state)
        startActivity(Intent(Intent.ACTION_VIEW, SpotifyAuth.authorizationUrl(clientId, SPOTIFY_REDIRECT_URI, verifier, state).toUri()))
        finish()
    }

    private fun handleRedirect(data: Uri) {
        val code = data.getQueryParameter("code")
        val state = data.getQueryParameter("state")
        val pending = PendingSpotifyLogin(this).consume()
        val clientId = SpotifySettings(this).clientId
        if (code == null || state == null || pending == null || state != pending.state || clientId == null) {
            toastAndFinish("Spotify sign-in failed or was cancelled")
            return
        }
        lifecycleScope.launch {
            when (val result = SpotifyTokenExchange.exchangeCode(clientId, SPOTIFY_REDIRECT_URI, code, pending.verifier)) {
                is TokenResult.Success -> {
                    SpotifyTokenStore(this@SpotifyLoginActivity).tokens = result.tokens
                    toastAndFinish("Signed in to Spotify")
                }
                is TokenResult.Failure -> toastAndFinish(SPOTIFY_SIGN_IN_FAILURE_MESSAGE)
            }
        }
    }

    private fun toastAndFinish(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }
}

/**
 * The user-facing message for a failed Spotify sign-in - deliberately generic, never
 * [TokenResult.Failure.message] itself: that can be Spotify's raw token-endpoint response body
 * (see [SpotifyTokenExchange]), and CLAUDE.md's convention is to never surface a raw cloud-API
 * response body to the user. A plain constant (not a function over the [TokenResult.Failure])
 * since the message never depends on it - review (MR !40) flagged an earlier version that took
 * an unused [TokenResult.Failure] parameter just to return this same constant either way.
 */
internal const val SPOTIFY_SIGN_IN_FAILURE_MESSAGE = "Spotify sign-in failed. Try again."
