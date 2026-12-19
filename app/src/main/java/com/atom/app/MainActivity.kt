package com.atom.app

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.atom.app.audio.CaptureService

class MainActivity : ComponentActivity() {
    private var isListening by mutableStateOf(false)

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
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StatusScreen(statusText(isListening))
                }
            }
        }
        requestPermissionsAndStart()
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
        isListening = true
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

@Composable
fun StatusScreen(text: String) {
    Text(text = text)
}

/** Pure so it can be unit-tested without a device or emulator. */
fun statusText(isListening: Boolean): String =
    if (isListening) "Atom is listening" else "Atom is idle"
