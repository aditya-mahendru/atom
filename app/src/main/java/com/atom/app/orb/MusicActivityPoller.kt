package com.atom.app.orb

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

private const val POLL_INTERVAL_MS = 400L

/**
 * A cheap, cached `AudioManager.isMusicActive()` the orb's per-frame [OrbInputs] can read with a
 * plain field access - [OrbRenderer] calls its inputs provider on the GL thread every frame
 * (around 60 times a second), and `isMusicActive()` itself is a binder call into AudioService, not
 * something to make that often. Source-agnostic on purpose: it reports true for any active music
 * stream, not just Spotify Connect specifically, which is still blocked (story #22) - Bluetooth
 * A2DP sink playback (story #14) already works and reports through this same system API.
 */
class MusicActivityPoller(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    @Volatile var isActive: Boolean = false
        private set

    private val poll = object : Runnable {
        override fun run() {
            isActive = audioManager?.isMusicActive == true
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun start() {
        handler.post(poll)
    }

    fun stop() {
        handler.removeCallbacks(poll)
    }
}
