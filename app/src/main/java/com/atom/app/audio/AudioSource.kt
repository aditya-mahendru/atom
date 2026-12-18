package com.atom.app.audio

import kotlinx.coroutines.flow.Flow

const val SAMPLE_RATE_HZ = 16_000

/**
 * A source of mono PCM16 audio frames at [SAMPLE_RATE_HZ].
 *
 * Collecting the returned flow starts capture; cancelling the collection (or the flow
 * completing) stops it and releases any underlying hardware. This makes "stop capturing"
 * just "stop collecting" - there's no separate start()/stop() pair to keep in sync.
 */
interface AudioSource {
    fun frames(): Flow<ShortArray>
}
