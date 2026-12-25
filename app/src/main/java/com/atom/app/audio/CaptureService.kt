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
import com.atom.app.calendar.AndroidCalendarReader
import com.atom.app.calendar.EventsTodayTool
import com.atom.app.calendar.NextEventTool
import com.atom.app.music.NextTrackTool
import com.atom.app.music.PauseMusicTool
import com.atom.app.music.PlayMusicTool
import com.atom.app.music.PreviousTrackTool
import com.atom.app.music.SeekMusicTool
import com.atom.app.music.SpotifyMusicController
import com.atom.app.music.SpotifySettings
import com.atom.app.music.SpotifyTokenStore
import com.atom.app.music.TransferPlaybackTool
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        // AtomTalkState is a process-wide singleton (TalkState.kt) that can outlive a service
        // instance - a process kill skips onDestroy's own reset, so without this, a fresh
        // instance's UI (the orb, the mic icon) could still show whatever talk state the last one
        // left behind, even though this brand new controller hasn't done anything yet.
        AtomTalkState.setTalk(TalkState.OFF)
        AtomTalkState.setMuted(controller.isMuted)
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
                wakeWordModel = assets.open("wakeword/hey_atom.onnx").use { it.readBytes() },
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
        val calendarReader = AndroidCalendarReader(this)
        val musicController = SpotifySettings(this).clientId?.let { clientId ->
            SpotifyMusicController(SpotifyTokenStore(this), clientId)
        }
        val musicTools = musicController?.let { controller ->
            listOf(
                PlayMusicTool(controller),
                PauseMusicTool(controller),
                NextTrackTool(controller),
                PreviousTrackTool(controller),
                SeekMusicTool(controller),
                TransferPlaybackTool(controller),
            )
        }.orEmpty()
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
                EventsTodayTool(calendarReader),
                NextEventTool(calendarReader),
            ) + musicTools,
        )
        val androidTts = AndroidTextToSpeech(this)
        val tts: TextToSpeech = FallbackTextToSpeech(
            primary = OpenAiTextToSpeech(apiKey = apiKey, play = { bytes -> playMp3(bytes, cacheDir) }),
            fallback = androidTts,
        )
        val commandRecorder = CommandRecorder()
        val audioCue: AudioCue = ChimeAudioCue()
        val musicDucker = MusicDucker(musicController)
        val localPlaybackDucker = LocalPlaybackDucker(this)
        // Lets a question-shaped reply ("For how long?") keep listening for the answer without a
        // fresh wake-word detection (story #35). respond() is the same agent.respond(...) call
        // the initial turn uses, so it reuses OpenAiLlmAgent's own short-window follow-up context
        // rather than this duplicating any conversation-history handling. audioCue.done() is
        // deliberately not played here: it means "turn over", and playing it right after a
        // question would tell the user the opposite of what's actually happening (that Atom is
        // about to keep listening). The caller plays it once, after listenWhileQuestioning
        // returns - whether that's after 0 follow-ups or several.
        val followUpListener = FollowUpListener(
            listen = listen@{
                audioCue.heard()
                AtomTalkState.setTalk(TalkState.LISTENING)
                val heard = commandRecorder.recordUntilSilence(AtomAudioBus.frames)
                if (!heard.hasSpoken) return@listen null
                AtomTalkState.setTalk(TalkState.THINKING)
                val result = speechToText.transcribe(heard.samples, SAMPLE_RATE_HZ)
                Log.i("CaptureService", "Follow-up transcription result: ${result.logSafeSummary()}")
                (result as? TranscriptionResult.Success)?.text
            },
            respond = { text ->
                val result = agent.respond(text)
                Log.i("CaptureService", "Follow-up agent reply: ${result.agentLogSafeSummary()}")
                result
            },
            speak = { text ->
                AtomTalkState.setTalk(TalkState.SPEAKING)
                tts.speakSentences(text)
            },
        )
        try {
            val monitor = WakeWordMonitor(AtomAudioBus, detector)
            coroutineScope {
                launch {
                    // A plain collect{} lambda runs to completion before the flow's next emission
                    // is delivered - it wouldn't let a new "Hey Atom" interrupt one already being
                    // handled. Running each one as its own cancellable child job, and cancelling
                    // whatever's still running first, is what makes barge-in (talking over a reply
                    // or music) actually stop the old interaction instead of just queuing behind
                    // it. Wake-word detection itself is never suppressed while handling one of
                    // these any more (see AcousticEchoCanceler in MicAudioSource) - that's what
                    // lets a genuine new wake word arrive while Atom is still speaking at all.
                    var current: Job? = null
                    monitor.detections.collect {
                        current?.cancel()
                        current = launch {
                            Log.i("CaptureService", "Wake word detected")
                            audioCue.heard()
                            AtomTalkState.setTalk(TalkState.LISTENING)
                            // Not awaited: duck() makes real Spotify HTTP calls, and recording
                            // should start immediately, not after a network round trip - a
                            // slightly late duck is fine, a clipped command isn't.
                            launch { musicDucker.duck() }
                            localPlaybackDucker.duck()
                            try {
                                // No settle delay before this (see story #38): AtomAudioBus is a
                                // replay=0 SharedFlow, so waiting here would silently drop frames
                                // rather than buffer them, clipping the start of a command. AEC
                                // (story #16) already cancels this device's own speaker output -
                                // including the "heard you" chime - out of what the mic hears, so
                                // there's nothing left for a delay to protect against.
                                val recorded = commandRecorder.recordUntilSilence(AtomAudioBus.frames)
                                AtomTalkState.setTalk(TalkState.THINKING)
                                val result = speechToText.transcribe(recorded.samples, SAMPLE_RATE_HZ)
                                Log.i("CaptureService", "Transcription result: ${result.logSafeSummary()}")
                                if (result is TranscriptionResult.Success) {
                                    if (isStopCommand(result.text) && RingingService.ringingReminderId.value != null) {
                                        Log.i("CaptureService", "\"Stop\" silencing a ringing timer, no LLM call")
                                        startService(Intent(this@CaptureService, RingingService::class.java).setAction(RingingService.ACTION_STOP))
                                    } else {
                                        val reply = agent.respond(result.text)
                                        Log.i("CaptureService", "Agent reply: ${reply.agentLogSafeSummary()}")
                                        if (reply is AgentResult.Success) {
                                            AtomTalkState.setTalk(TalkState.SPEAKING)
                                            tts.speakSentences(reply.text)
                                            followUpListener.listenWhileQuestioning(reply.text)
                                            audioCue.done()
                                        }
                                    }
                                }
                            } finally {
                                localPlaybackDucker.restore()
                                // A barge-in cancels this job to start the next one - finally
                                // still runs, but a cancelled Job's own suspend calls (restore()
                                // calls the real setVolume network request) throw immediately
                                // without NonCancellable, so the duck from *this* interaction
                                // would never actually get restored.
                                withContext(NonCancellable) { musicDucker.restore() }
                                AtomTalkState.setTalk(TalkState.OFF)
                            }
                        }
                    }
                }
                launch { listenForStopWhileRinging(commandRecorder, speechToText) }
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
            audioCue.release()
        }
    }

    /**
     * Once something is already ringing loudly, requiring the wake word first before "stop"
     * works isn't what anyone reasonably expects from an alarm - unlike every other command, this
     * one listens directly, without "alexa" first. Only actually records during the quiet gaps
     * between announcements ([RingingService.isAnnouncing]): recording through the announcement
     * itself would feed Atom's own voice to Whisper as if it were the user, every single cycle.
     *
     * `while (true)` rather than an explicit `isActive` check: every suspend call in this loop
     * ([kotlinx.coroutines.flow.first], [CommandRecorder.recordUntilSilence],
     * [WhisperSpeechToText.transcribe]) already propagates cancellation on its own, the same as
     * any other structured-concurrency coroutine - an extra check here would just be redundant.
     */
    private suspend fun listenForStopWhileRinging(commandRecorder: CommandRecorder, speechToText: WhisperSpeechToText) {
        while (true) {
            RingingService.ringingReminderId.first { it != null }
            while (RingingService.ringingReminderId.value != null) {
                RingingService.isAnnouncing.first { !it }
                if (RingingService.ringingReminderId.value == null) break
                val recorded = commandRecorder.recordUntilSilence(AtomAudioBus.frames)
                // CommandRecorder itself now reports whether it ever heard real speech
                // (recorded.hasSpoken), rather than this loop inferring it from clip duration -
                // a duration guard would need to track CommandRecorder's own leading-silence
                // timeout to stay correct, and silently drift out of sync with it otherwise.
                // Separately, loud-enough ambient noise (a TV, music, a fan) can mean
                // CommandRecorder's own silence detection never triggers at all, running all the
                // way to its 15s cap - continuous noise, not a brief utterance (a genuine "stop"
                // would have been followed by its own trailing silence well before 15s, even in
                // an ordinarily noisy room). Skip transcribing either case, rather than looping an
                // unbounded number of paid calls for as long as the room is too quiet or too loud
                // for CommandRecorder to tell "said nothing" apart from "said something".
                val durationMs = recorded.samples.size * 1_000L / SAMPLE_RATE_HZ
                if (!recorded.hasSpoken || durationMs >= commandRecorder.maxDurationMs) continue
                val result = speechToText.transcribe(recorded.samples, SAMPLE_RATE_HZ)
                if (result is TranscriptionResult.Success && isStopCommand(result.text)) {
                    Log.i("CaptureService", "\"Stop\" silencing a ringing timer, no wake word, no LLM call")
                    startService(Intent(this, RingingService::class.java).setAction(RingingService.ACTION_STOP))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TOGGLE_MUTE) {
            controller.toggleMute()
        } else if (!controller.isCapturing && !controller.isMuted) {
            controller.start()
        }
        AtomTalkState.setMuted(controller.isMuted)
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
        AtomTalkState.setMuted(controller.isMuted)
        AtomTalkState.setTalk(TalkState.OFF)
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
