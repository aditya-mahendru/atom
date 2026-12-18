package com.atom.app.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.atom.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Keeps listening with the screen off, like a speaker. Started explicitly from the UI (not on
 * boot - recent Android versions don't allow a microphone foreground service to start directly
 * from boot; see story 13).
 */
class CaptureService : Service() {
    companion object {
        const val ACTION_TOGGLE_MUTE = "com.atom.app.audio.action.TOGGLE_MUTE"
        private const val CHANNEL_ID = "atom_listening"
        private const val NOTIFICATION_ID = 1

        /** Set only while a service instance is alive, for androidTest to observe real on-device behavior. */
        @Volatile internal var runningInstance: CaptureService? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal lateinit var controller: CaptureController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = CaptureController(MicAudioSource(), AtomAudioBus, scope) { error ->
            Log.e("CaptureService", "Audio capture failed", error)
        }
        createNotificationChannel()
        runningInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TOGGLE_MUTE) {
            controller.toggleMute()
        } else if (!controller.isCapturing && !controller.isMuted) {
            controller.start()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, buildNotification(), foregroundServiceType())
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        // Not START_STICKY: a system restart after process death would have no foreground UI,
        // and starting a microphone foreground service from that background state throws a
        // SecurityException on API 34+. The user re-opening the app starts it again instead.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        controller.mute()
        scope.cancel()
        runningInstance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun foregroundServiceType() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Listening", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val toggleIntent = Intent(this, CaptureService::class.java).setAction(ACTION_TOGGLE_MUTE)
        val togglePendingIntent = PendingIntent.getService(
            this, 0, toggleIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val (title, actionLabel) = if (controller.isMuted) {
            "Atom is muted" to "Unmute"
        } else {
            "Atom is listening" to "Mute"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setSmallIcon(R.drawable.ic_atom_notification)
            .setOngoing(true)
            .addAction(0, actionLabel, togglePendingIntent)
            .build()
    }
}
