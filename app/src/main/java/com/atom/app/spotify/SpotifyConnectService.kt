package com.atom.app.spotify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.atom.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val CHANNEL_ID = "atom_spotify_connect"
private const val NOTIFICATION_ID = 3
private const val DEVICE_NAME = "Atom"

/**
 * Hosts librespot's Spotify Connect session as a foreground service, matching
 * CaptureService/RingingService's own pattern. Holds a [WifiManager.MulticastLock] the whole time
 * it's running: mDNS (`with-libmdns`, what makes this device show up in Spotify's device list at
 * all) depends on multicast packets, which Android's WiFi stack drops by default otherwise - a
 * standard gotcha for any mDNS-based discovery on Android, not specific to librespot.
 */
class SpotifyConnectService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var multicastLock: WifiManager.MulticastLock? = null

    // onStartCommand can run more than once per Service instance (e.g. the activity launching
    // again while this is already running) - without this, each call would re-acquire a
    // multicast lock without releasing the last one, and start a second native session on top of
    // the first (LibrespotBridge.nativeStart itself also guards against this, but this is the
    // layer that should normally prevent it from being attempted at all, same as CaptureService's
    // own isCapturing/isMuted check).
    @Volatile private var started = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        if (!started) {
            started = true
            acquireMulticastLock()
            // nativeStart blocks (inside Rust, waiting on Spotify's own discovery handshake) until
            // this device is actually selected from the device list - Dispatchers.IO rather than
            // Default, since this is long, indefinite blocking, not CPU work.
            scope.launch {
                val connected = LibrespotBridge.nativeStart(applicationContext, DEVICE_NAME)
                if (!connected) {
                    Log.w("SpotifyConnectService", "nativeStart failed, stopping")
                    stopSelf()
                }
            }
        }
        // Not START_STICKY: matches CaptureService's own reasoning - a system restart after
        // process death would have no foreground UI to restart this from.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        LibrespotBridge.nativeStop()
        multicastLock?.let { if (it.isHeld) it.release() }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireMulticastLock() {
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifiManager.createMulticastLock("atom_spotify_connect").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Spotify Connect", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Atom is available on Spotify Connect")
            .setSmallIcon(R.drawable.ic_atom_notification)
            .setOngoing(true)
            .build()
}
