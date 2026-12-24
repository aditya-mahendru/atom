package com.atom.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Requests transient "duck" audio focus for the duration of a wake-word interaction, so whatever
 * app is actually playing audio through this phone's own speaker (a local music app, a podcast,
 * Spotify playing locally rather than on a Connect device) lowers its own volume cooperatively
 * while Atom listens and speaks - the standard Android mechanism for this, and the only one that
 * works regardless of which app is making the sound. [MusicDucker]'s Spotify Connect volume call
 * is separate and still needed: it only reaches a Connect *device*, which may not be this phone
 * (or may not honor audio focus the way a well-behaved local Android app does).
 */
class LocalPlaybackDucker(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .build()

    fun duck() {
        audioManager?.requestAudioFocus(request)
    }

    fun restore() {
        audioManager?.abandonAudioFocusRequest(request)
    }
}
