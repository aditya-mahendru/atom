package com.atom.app

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.atom.app.audio.AtomMicLevel
import com.atom.app.audio.AtomTalkState
import com.atom.app.audio.CaptureService
import com.atom.app.calendar.AndroidCalendarReader
import com.atom.app.music.MusicDisplayRoot
import com.atom.app.music.SpotifyMusicController
import com.atom.app.music.SpotifySettings
import com.atom.app.music.SpotifyTokenStore
import com.atom.app.orb.MusicActivityPoller
import com.atom.app.orb.OrbInputs
import com.atom.app.ui.AtomTheme

class MainActivity : ComponentActivity() {
    // Built in onCreate(), not as a field initializer: the Activity's Context isn't attached yet
    // during its own constructor (attachBaseContext runs later), so MusicActivityPoller's
    // getSystemService call would hit a null base context if built here as a property.
    private lateinit var musicActivityPoller: MusicActivityPoller

    private val requestPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) {
            startCaptureService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // This is meant to run as an always-visible ambient display, not a phone screen someone is
        // actively holding - it shouldn't time out and lock, and the status/notification bar
        // shouldn't sit on top of the clock.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        musicActivityPoller = MusicActivityPoller(this)
        musicActivityPoller.start()
        setContent {
            // remembered, not built inline: this composable scope can recompose (e.g. once
            // MusicDisplayRoot's own polling starts changing state it hoists up here) and a fresh
            // SpotifyMusicController - with its own OkHttpClient and connection pool - would
            // restart MusicDisplayRoot's polling loop every time, since that LaunchedEffect is
            // keyed on this instance.
            val musicController = remember { SpotifySettings(this).clientId?.let { SpotifyMusicController(SpotifyTokenStore(this), it) } }
            AtomTheme {
                MusicDisplayRoot(
                    calendarReader = AndroidCalendarReader(this),
                    musicController = musicController,
                    orbInputs = {
                        OrbInputs(
                            talk = AtomTalkState.talk.value,
                            musicPlaying = musicActivityPoller.isActive,
                            muted = AtomTalkState.muted.value,
                            micLevel = AtomMicLevel.level.value,
                        )
                    },
                    talkState = AtomTalkState.talk,
                )
            }
        }
        requestPermissionsAndStart()
        // SpotifyConnectService (story 22) is NOT started here - Spotify blocks any newly-
        // enrolled third-party "eSDK v1" device (this one included) from fetching audio
        // decryption keys at all, a deliberate server-side policy with no client-side fix (see
        // CLAUDE.md's story 22 notes). The service itself is left in place, working and tested up
        // to that point, in case Spotify ever lifts this - just not auto-started while it can't
        // actually play anything.
    }

    override fun onDestroy() {
        musicActivityPoller.stop()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // System bars can reappear after a swipe-in or a permission dialog; put them away again
        // whenever this activity regains focus, rather than only once at launch.
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun requestPermissionsAndStart() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CALENDAR)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        val alreadyGranted = needed.all {
            ContextCompat.checkSelfPermission(this, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (alreadyGranted) {
            startCaptureService()
        } else {
            requestPermissions.launch(needed.toTypedArray())
        }
        requestExactAlarmPermissionIfNeeded()
    }

    private fun startCaptureService() {
        ContextCompat.startForegroundService(this, Intent(this, CaptureService::class.java))
    }

    /**
     * Since Android 14 (API 34), `SCHEDULE_EXACT_ALARM` is no longer pre-granted to newly
     * installed apps targeting API 33+ - without this, timers set by voice would silently never
     * actually fire on a fresh install. There's no runtime-permission dialog for this one; it's a
     * dedicated settings screen the user has to flip a switch on.
     */
    private fun requestExactAlarmPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val alarmManager = getSystemService(AlarmManager::class.java)
        if (alarmManager.canScheduleExactAlarms()) return
        startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:$packageName".toUri()),
        )
    }
}
