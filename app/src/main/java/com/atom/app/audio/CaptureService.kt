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
import com.atom.app.agent.AgentResult
import com.atom.app.agent.CurrentTimeTool
import com.atom.app.agent.LlmAgent
import com.atom.app.agent.OpenAiChatModel
import com.atom.app.agent.OpenAiLlmAgent
import com.atom.app.agent.logSafeSummary as agentLogSafeSummary
import com.atom.app.secrets.ApiKeyStore
import com.atom.app.speech.CommandRecorder
import com.atom.app.speech.TranscriptionResult
import com.atom.app.speech.WhisperSpeechToText
import com.atom.app.speech.logSafeSummary
import com.atom.app.timers.CancelReminderTool
import com.atom.app.timers.ListRemindersTool
import com.atom.app.timers.ReminderManager
import com.atom.app.timers.ReminderScheduler
import com.atom.app.timers.ReminderStore
import com.atom.app.timers.RingingService
import com.atom.app.timers.SetAlarmTool
import com.atom.app.timers.SetTimerTool
import com.atom.app.timers.StopRingingTool
import com.atom.app.timers.isStopCommand
import com.atom.app.tts.AndroidTextToSpeech
import com.atom.app.tts.FallbackTextToSpeech
import com.atom.app.tts.OpenAiTextToSpeech
import com.atom.app.tts.TextToSpeech
import com.atom.app.tts.playMp3
import com.atom.app.tts.speakSentences
import com.atom.app.wakeword.WakeWordDetector
import com.atom.app.wakeword.WakeWordMonitor
import com.atom.app.wakeword.WakeWordSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
        // Off the main thread: building the ONNX sessions is too slow to risk blocking onCreate().
        scope.launch { runWakeWordDetection() }
    }

    private suspend fun runWakeWordDetection() {
        val detector = try {
            WakeWordDetector(
                melspectrogramModel = assets.open("wakeword/melspectrogram.onnx").use { it.readBytes() },
                embeddingModel = assets.open("wakeword/embedding_model.onnx").use { it.readBytes() },
                wakeWordModel = assets.open("wakeword/alexa_v0.1.onnx").use { it.readBytes() },
                threshold = WakeWordSettings(this).threshold,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("CaptureService", "Failed to initialize wake word detection", e)
            return
        }
        val apiKey = { ApiKeyStore(this).openAiApiKey }
        val speechToText = WhisperSpeechToText(apiKey = apiKey)
        val reminders = ReminderManager(ReminderStore(this), ReminderScheduler(this))
        // Defensive: guarantees every persisted reminder still has an OS-level alarm actually
        // scheduled, even if the process died at some unlucky point between the two.
        reminders.rescheduleAll()
        val agent: LlmAgent = OpenAiLlmAgent(
            OpenAiChatModel(apiKey = apiKey),
            tools = listOf(
                CurrentTimeTool(),
                SetTimerTool(reminders),
                SetAlarmTool(reminders),
                ListRemindersTool(reminders),
                CancelReminderTool(reminders),
                StopRingingTool(stopRinging = {
                    startService(Intent(this, RingingService::class.java).setAction(RingingService.ACTION_STOP))
                }),
            ),
        )
        val androidTts = AndroidTextToSpeech(this)
        val tts: TextToSpeech = FallbackTextToSpeech(
            primary = OpenAiTextToSpeech(apiKey = apiKey, play = { bytes -> playMp3(bytes, cacheDir) }),
            fallback = androidTts,
        )
        val commandRecorder = CommandRecorder()
        try {
            val monitor = WakeWordMonitor(AtomAudioBus, detector)
            coroutineScope {
                launch {
                    monitor.detections.collect {
                        Log.i("CaptureService", "Wake word detected")
                        val audio = commandRecorder.recordUntilSilence(AtomAudioBus.frames)
                        val result = speechToText.transcribe(audio, SAMPLE_RATE_HZ)
                        Log.i("CaptureService", "Transcription result: ${result.logSafeSummary()}")
                        if (result is TranscriptionResult.Success) {
                            if (isStopCommand(result.text) && RingingService.ringingReminderId != null) {
                                Log.i("CaptureService", "\"Stop\" silencing a ringing timer, no LLM call")
                                startService(Intent(this@CaptureService, RingingService::class.java).setAction(RingingService.ACTION_STOP))
                            } else {
                                val reply = agent.respond(result.text)
                                Log.i("CaptureService", "Agent reply: ${reply.agentLogSafeSummary()}")
                                if (reply is AgentResult.Success) {
                                    // suppressed, not mute()/unmute(): the mic stays physically
                                    // capturing, so there's nothing for the user's own manual mute
                                    // (via the notification) to race against while Atom is speaking.
                                    monitor.suppressed = true
                                    try {
                                        tts.speakSentences(reply.text)
                                    } finally {
                                        monitor.suppressed = false
                                    }
                                }
                            }
                        }
                    }
                }
                monitor.run()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("CaptureService", "Wake word detection failed", e)
        } finally {
            // Only reached once collection has actually stopped (cancellation included), never
            // while detector.process() might still be running on another thread: closing a native
            // ONNX session out from under an in-flight call risks a native crash, not just a
            // caught Kotlin exception.
            detector.close()
            androidTts.shutdown()
        }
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
        scope.cancel() // triggers runWakeWordDetection()'s own finally, asynchronously but safely ordered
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
