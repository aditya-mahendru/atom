package com.atom.app.music

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
private val lenientJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresInSeconds: Long,
)

/** What came back from exchanging a code or a refresh token - [TokenResult.Failure] covers both a
 * network problem and Spotify rejecting the request outright (an expired/revoked refresh token),
 * since either way there's nothing to store and the caller needs to fall back to signing in again. */
sealed interface TokenResult {
    data class Success(val tokens: SpotifyTokens) : TokenResult
    data class Failure(val message: String) : TokenResult
}

/**
 * The two network calls PKCE needs after [SpotifyAuth] builds the login URL: trading the
 * authorization code for tokens, and later refreshing them. A plain function, not a class, since
 * neither call has any state of its own to hold - everything it needs comes in as arguments.
 */
object SpotifyTokenExchange {
    suspend fun exchangeCode(
        clientId: String,
        redirectUri: String,
        code: String,
        codeVerifier: String,
        clock: () -> Long = System::currentTimeMillis,
        client: OkHttpClient = OkHttpClient(),
        tokenUrl: String = TOKEN_URL,
    ): TokenResult {
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", redirectUri)
            .add("client_id", clientId)
            .add("code_verifier", codeVerifier)
            .build()
        return request(client, tokenUrl, body, clock, existingRefreshToken = null)
    }

    /** [existingRefreshToken] carries over into the result if Spotify's response omits a new one -
     * refresh responses don't always include a fresh refresh_token, per Spotify's own docs. */
    suspend fun refresh(
        clientId: String,
        existingRefreshToken: String,
        clock: () -> Long = System::currentTimeMillis,
        client: OkHttpClient = OkHttpClient(),
        tokenUrl: String = TOKEN_URL,
    ): TokenResult {
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", existingRefreshToken)
            .add("client_id", clientId)
            .build()
        return request(client, tokenUrl, body, clock, existingRefreshToken)
    }

    private suspend fun request(
        client: OkHttpClient,
        tokenUrl: String,
        body: FormBody,
        clock: () -> Long,
        existingRefreshToken: String?,
    ): TokenResult = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(tokenUrl).post(body).build()
        try {
            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use TokenResult.Failure("Spotify token endpoint returned ${response.code}: $responseBody")
                }
                val parsed = try {
                    lenientJson.decodeFromString<TokenResponse>(responseBody)
                } catch (e: Exception) {
                    return@use TokenResult.Failure("couldn't parse Spotify's token response: ${e.message}")
                }
                val refreshToken = parsed.refreshToken ?: existingRefreshToken
                    ?: return@use TokenResult.Failure("no refresh_token in the response and none to carry over")
                TokenResult.Success(
                    SpotifyTokens(
                        accessToken = parsed.accessToken,
                        refreshToken = refreshToken,
                        expiresAtEpochMs = clock() + parsed.expiresInSeconds * 1000,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            TokenResult.Failure(e.message ?: "network error")
        }
    }
}
