package com.atom.app.timers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.atom.app.R
import com.atom.app.secrets.ApiKeyStore
import com.atom.app.tts.AndroidTextToSpeech
import com.atom.app.tts.FallbackTextToSpeech
import com.atom.app.tts.OpenAiTextToSpeech
import com.atom.app.tts.TextToSpeech
import com.atom.app.tts.playMp3
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val CHANNEL_ID = "atom_ringing"
private const val NOTIFICATION_ID = 2
private const val ANNOUNCEMENT_INTERVAL_MS = 4_000L
private const val MAX_RING_DURATION_MS = 5 * 60 * 1000L

/**
 * Announces a fired [Reminder] on a loop (via the same [TextToSpeech] stack as a spoken reply,
 * not a separate alert-tone asset) until silenced. A foreground service, not just a one-shot
 * sound, since actually ringing - not just beeping once - is the point of an alarm/timer.
 */
class RingingService : Service() {
    companion object {
        const val EXTRA_ID = "reminder_id"
        const val EXTRA_NAME = "reminder_name"
        const val EXTRA_KIND = "reminder_kind"
        const val ACTION_STOP = "com.atom.app.timers.action.STOP"

        /** Non-null only while something is actively ringing. [com.atom.app.audio.CaptureService]
         * reacts to it directly (via [kotlinx.coroutines.flow.first]/`collect`, not polling) to
         * recognize "stop" without a call to the LLM, *and* without needing the wake word first -
         * once something is already ringing loudly, requiring "alexa" first before "stop" works
         * isn't what anyone reasonably expects from an alarm. */
        private val _ringingReminderId = MutableStateFlow<String?>(null)
        val ringingReminderId: StateFlow<String?> = _ringingReminderId.asStateFlow()

        /** True only while actually outputting an announcement. Listening for "stop" without the
         * wake word means recording continuously while ringing - without gating on this, that
         * recording would pick up the announcement's own loud audio as "speech" and send it to
         * Whisper every cycle, instead of listening during the quiet gaps between announcements. */
        private val _isAnnouncing = MutableStateFlow(false)
        val isAnnouncing: StateFlow<Boolean> = _isAnnouncing.asStateFlow()
    }

    // The job and its TTS engine are constructed together and swapped into place in one atomic
    // step (CaptureController's exact pattern for the exact same reason): writing the engine to a
    // plain field *from inside* the coroutine that uses it left a real window where a concurrent
    // stop/replace on this service's own thread could read a stale or null engine, since the two
    // threads disagreed about what "currently ringing" meant at that instant.
    private sealed interface RingState {
        data object Idle : RingState
        data class Ringing(val job: Job, val tts: AndroidTextToSpeech) : RingState
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val state = AtomicReference<RingState>(RingState.Idle)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRinging()
            return START_NOT_STICKY
        }

        val id = intent?.getStringExtra(EXTRA_ID)
        val name = intent?.getStringExtra(EXTRA_NAME).orEmpty()
        val kindLabel = if (intent?.getStringExtra(EXTRA_KIND) == ReminderKind.ALARM.name) "alarm" else "timer"
        if (id == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        ReminderManager(ReminderStore(this), ReminderScheduler(this)).consume(id)
        _ringingReminderId.value = id
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, buildNotification(name, kindLabel), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, buildNotification(name, kindLabel))
        }

        startRinging(name, kindLabel)
        return START_NOT_STICKY
    }

    private fun startRinging(name: String, kindLabel: String) {
        // Built synchronously, on this (main) thread, before the coroutine that uses it even
        // starts (CoroutineStart.LAZY) - so the engine is always reachable through `state` before
        // any work that could race with a concurrent stop/replace begins.
        val tts = AndroidTextToSpeech(this)
        // `ringing` is read back (via the `myRinging` lambda below) only once the coroutine body
        // is already running, which CoroutineStart.LAZY + the explicit job.start() below
        // guarantees happens after this var is assigned - a forward reference, not a race: the
        // Ringing instance needs the Job inside it, and the coroutine needs that *exact* Ringing
        // instance (not a structurally-equal new one - AtomicReference.compareAndSet compares by
        // reference, not value, so reconstructing one later would never match what's stored here).
        lateinit var ringing: RingState.Ringing
        val job = scope.launch(start = CoroutineStart.LAZY) { announce(name, kindLabel, tts) { ringing } }
        ringing = RingState.Ringing(job, tts)
        // A second reminder firing while one is already ringing replaces it this way, rather
        // than the two announcement loops (and their TTS engines) overlapping.
        (state.getAndSet(ringing) as? RingState.Ringing)?.let {
            it.job.cancel()
            it.tts.shutdown()
        }
        job.start()
    }

    private suspend fun announce(name: String, kindLabel: String, androidFallback: AndroidTextToSpeech, myRinging: () -> RingState.Ringing) {
        val text = announcementText(name, kindLabel)
        // Synthesized at most once per ring: the cloud call's bytes are captured here and replayed
        // directly on every later loop, instead of paying for (and waiting on) the same OpenAI TTS
        // request again every 4 seconds for as long as nobody silences it.
        var cachedAudio: ByteArray? = null
        val apiKey = { ApiKeyStore(this).openAiApiKey }
        val speaker: TextToSpeech = FallbackTextToSpeech(
            primary = OpenAiTextToSpeech(apiKey = apiKey, play = { bytes -> cachedAudio = bytes; playMp3(bytes, cacheDir) }),
            fallback = androidFallback,
        )

        val startedAt = System.currentTimeMillis()
        while (coroutineContext.isActive && System.currentTimeMillis() - startedAt < MAX_RING_DURATION_MS) {
            val audio = cachedAudio
            _isAnnouncing.value = true
            try {
                if (audio != null) playMp3(audio, cacheDir) else speaker.speak(text)
            } finally {
                _isAnnouncing.value = false
            }
            delay(ANNOUNCEMENT_INTERVAL_MS)
        }
        if (!coroutineContext.isActive) return // already cancelled - stopRinging()/startRinging() already own cleanup

        // MAX_RING_DURATION_MS elapsed on its own, rather than being silenced - only tear
        // anything down if `state` still holds this *exact* Ringing instance (reference equality,
        // which is what compareAndSet actually checks): a stale, already-cancelled job reaching
        // this point must never clobber a *newer* ring that replaced it in the meantime (the same
        // compareAndSet-over-getAndSet reasoning CaptureController's own job-completion handler uses).
        if (state.compareAndSet(myRinging(), RingState.Idle)) {
            androidFallback.shutdown()
            _ringingReminderId.value = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopRinging() {
        (state.getAndSet(RingState.Idle) as? RingState.Ringing)?.let {
            it.job.cancel()
            it.tts.shutdown()
        }
        _ringingReminderId.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        (state.getAndSet(RingState.Idle) as? RingState.Ringing)?.let {
            it.job.cancel()
            it.tts.shutdown()
        }
        _ringingReminderId.value = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Timers and alarms", NotificationManager.IMPORTANCE_HIGH)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(name: String, kindLabel: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("$name $kindLabel")
            .setContentText("Say \"stop\" to silence")
            .setSmallIcon(R.drawable.ic_atom_notification)
            .setOngoing(true)
            .build()
}
