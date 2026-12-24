package com.atom.app.music

import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val API_BASE_URL = "https://api.spotify.com/v1"
private val lenientJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class PlayerResponse(
    @SerialName("is_playing") val isPlaying: Boolean = false,
    @SerialName("progress_ms") val progressMs: Long = 0,
    val item: TrackItem? = null,
)

@Serializable
private data class TrackItem(
    val name: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
    val artists: List<Artist> = emptyList(),
    val album: Album = Album(),
)

@Serializable
private data class Artist(val name: String = "")

@Serializable
private data class Album(val name: String = "")

@Serializable
private data class DevicesResponse(val devices: List<DeviceItem> = emptyList())

@Serializable
private data class DeviceItem(
    val id: String? = null,
    val name: String = "",
    val type: String = "",
    @SerialName("is_active") val isActive: Boolean = false,
    @SerialName("is_restricted") val isRestricted: Boolean = false,
    @SerialName("volume_percent") val volumePercent: Int? = null,
    @SerialName("supports_volume") val supportsVolume: Boolean = true,
)

@Serializable
private data class TransferRequest(@SerialName("device_ids") val deviceIds: List<String>, val play: Boolean)

/** The raw shape of an HTTP response, before it's turned into the per-endpoint [MusicResult] -
 * keeps the "retry once after a refresh" logic in [SpotifyMusicController.authorized] from needing
 * to know anything about what any particular endpoint's successful body looks like. */
private sealed interface RawOutcome {
    /** [bodyOrNull] is read fully before the response closes - never a live stream. */
    data class Ok(val code: Int, val bodyOrNull: String?) : RawOutcome
    data object Unauthorized : RawOutcome
    data object NotFound : RawOutcome
    data object RateLimited : RawOutcome
    data object NetworkFailure : RawOutcome
    data class OtherError(val code: Int) : RawOutcome
}

/**
 * [MusicController] backed by Spotify's Web API - this controls whatever Spotify thinks is the
 * active device on the account (any of the user's own devices, not necessarily this phone), which
 * is a genuinely different, OAuth-authorized surface from the Spotify *Connect* receiver story 22
 * attempted and hit Spotify's eSDK-v1 block on (see CLAUDE.md) - that story was about this phone
 * playing audio itself; this one is this phone remote-controlling playback elsewhere, which isn't
 * affected by that block at all.
 *
 * Every call retries exactly once after a transparent token refresh on a 401 - a second 401 (or a
 * refresh failure) means the refresh token itself was rejected, which only a fresh sign-in fixes,
 * so it's reported as [MusicResult.SignedOut] rather than retried further.
 */
class SpotifyMusicController(
    private val tokenStore: TokenStorage,
    private val clientId: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val client: OkHttpClient = OkHttpClient(),
    private val baseUrl: String = API_BASE_URL,
    private val tokenUrl: String? = null,
) : MusicController {
    override suspend fun nowPlaying(): MusicResult = authorized(
        request = { token -> Request.Builder().url("$baseUrl/me/player").header("Authorization", "Bearer $token").get().build() },
        onOk = { ok ->
            if (ok.code == 204) return@authorized MusicResult.NoActiveDevice
            val parsed = try {
                lenientJson.decodeFromString<PlayerResponse>(ok.bodyOrNull.orEmpty())
            } catch (e: Exception) {
                return@authorized MusicResult.UnknownError("couldn't parse Spotify's now-playing response: ${e.message}")
            }
            val item = parsed.item ?: return@authorized MusicResult.NoActiveDevice
            MusicResult.Playing(
                NowPlaying(
                    title = item.name,
                    artist = item.artists.joinToString(", ") { it.name },
                    album = item.album.name,
                    isPlaying = parsed.isPlaying,
                    progressMs = parsed.progressMs,
                    durationMs = item.durationMs,
                ),
            )
        },
    )

    override suspend fun play(): MusicResult = control("PUT", "/me/player/play")
    override suspend fun pause(): MusicResult = control("PUT", "/me/player/pause")
    override suspend fun next(): MusicResult = control("POST", "/me/player/next")
    override suspend fun previous(): MusicResult = control("POST", "/me/player/previous")
    override suspend fun seekTo(positionMs: Long): MusicResult = control("PUT", "/me/player/seek?position_ms=$positionMs")

    override suspend fun listDevices(): MusicResult = authorized(
        request = { token -> Request.Builder().url("$baseUrl/me/player/devices").header("Authorization", "Bearer $token").get().build() },
        onOk = { ok ->
            val parsed = try {
                lenientJson.decodeFromString<DevicesResponse>(ok.bodyOrNull.orEmpty())
            } catch (e: Exception) {
                return@authorized MusicResult.UnknownError("couldn't parse Spotify's device list response: ${e.message}")
            }
            MusicResult.Devices(
                parsed.devices.mapNotNull { device ->
                    val id = device.id ?: return@mapNotNull null
                    SpotifyDevice(
                        id = id,
                        name = device.name,
                        type = device.type,
                        isActive = device.isActive,
                        isRestricted = device.isRestricted,
                        volumePercent = if (device.supportsVolume) device.volumePercent else null,
                    )
                },
            )
        },
    )

    override suspend fun transferPlayback(deviceId: String): MusicResult = authorized(
        request = { token ->
            val body = lenientJson.encodeToString(TransferRequest(deviceIds = listOf(deviceId), play = true))
                .toRequestBody("application/json".toMediaType())
            Request.Builder().url("$baseUrl/me/player").header("Authorization", "Bearer $token").put(body).build()
        },
        onOk = { MusicResult.Success },
    )

    override suspend fun setVolume(deviceId: String, percent: Int): MusicResult =
        control("PUT", "/me/player/volume?volume_percent=$percent&device_id=${URLEncoder.encode(deviceId, "UTF-8")}")

    private suspend fun control(method: String, path: String): MusicResult = authorized(
        request = { token ->
            val builder = Request.Builder().url("$baseUrl$path").header("Authorization", "Bearer $token")
            if (method == "POST") builder.post("".toRequestBody()).build() else builder.put("".toRequestBody()).build()
        },
        onOk = { MusicResult.Success },
    )

    /** Gets a current access token (refreshing first if it's already expired, since sending a
     * known-stale one would just bounce off a 401 anyway), runs [request], and retries once after
     * a refresh if the first attempt still comes back 401 - that means Spotify rejected the token
     * itself (revoked access), not just normal expiry. */
    private suspend fun authorized(request: (String) -> Request, onOk: suspend (RawOutcome.Ok) -> MusicResult): MusicResult {
        val stored = tokenStore.tokens ?: return MusicResult.SignedOut
        // Tracks the latest refresh token actually saved, not just the one read at the start -
        // PKCE refresh responses can rotate it, and retrying a later 401 with the now-stale
        // pre-rotation token would needlessly sign the account out.
        var latestRefreshToken = stored.refreshToken
        val firstToken = if (stored.expiresAtEpochMs <= clock()) {
            when (val refreshed = doRefresh(latestRefreshToken)) {
                is TokenResult.Success -> {
                    latestRefreshToken = refreshed.tokens.refreshToken
                    refreshed.tokens.accessToken
                }
                is TokenResult.Failure -> return MusicResult.SignedOut
            }
        } else {
            stored.accessToken
        }

        suspend fun toMusicResult(outcome: RawOutcome): MusicResult? = when (outcome) {
            is RawOutcome.Ok -> onOk(outcome)
            RawOutcome.NotFound -> MusicResult.NoActiveDevice
            RawOutcome.RateLimited -> MusicResult.RateLimited
            RawOutcome.NetworkFailure -> MusicResult.NetworkError
            is RawOutcome.OtherError -> MusicResult.UnknownError("Spotify API returned ${outcome.code}")
            RawOutcome.Unauthorized -> null
        }

        toMusicResult(execute(request(firstToken)))?.let { return it }
        return when (val refreshed = doRefresh(latestRefreshToken)) {
            is TokenResult.Failure -> MusicResult.SignedOut
            is TokenResult.Success -> toMusicResult(execute(request(refreshed.tokens.accessToken))) ?: MusicResult.SignedOut
        }
    }

    private suspend fun doRefresh(refreshToken: String): TokenResult {
        val result = if (tokenUrl != null) {
            SpotifyTokenExchange.refresh(clientId, refreshToken, clock, client, tokenUrl)
        } else {
            SpotifyTokenExchange.refresh(clientId, refreshToken, clock, client)
        }
        if (result is TokenResult.Success) tokenStore.tokens = result.tokens
        return result
    }

    private suspend fun execute(request: Request): RawOutcome = withContext(Dispatchers.IO) {
        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    401 -> RawOutcome.Unauthorized
                    404 -> RawOutcome.NotFound
                    429 -> RawOutcome.RateLimited
                    else -> if (response.isSuccessful || response.code == 204) {
                        RawOutcome.Ok(response.code, response.body?.string())
                    } else {
                        RawOutcome.OtherError(response.code)
                    }
                }
            }
        } catch (e: IOException) {
            RawOutcome.NetworkFailure
        }
    }
}
