package com.atom.app.music

/** A test double: plain in-memory storage, standing in for [SpotifyTokenStore]'s encrypted
 * Keystore-backed storage, which needs a real AndroidKeyStore this JVM test doesn't have. */
class FakeTokenStorage(initial: SpotifyTokens? = null) : TokenStorage {
    override var tokens: SpotifyTokens? = initial
}
