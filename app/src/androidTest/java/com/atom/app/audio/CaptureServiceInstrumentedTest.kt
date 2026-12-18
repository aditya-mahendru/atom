package com.atom.app.audio

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.atom.app.MainActivity
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on the connected device: confirms the real foreground service actually starts capturing,
 * and that the mute action genuinely stops it (not just forwarding), end to end through the same
 * startService(ACTION_TOGGLE_MUTE) path the notification's PendingIntent uses.
 *
 * Launches through [MainActivity] rather than calling startForegroundService directly: Android
 * 14+ throws SecurityException starting a microphone foreground service from a context with no
 * visible app component, which is exactly the real crash CaptureService.kt guards against.
 */
@RunWith(AndroidJUnit4::class)
class CaptureServiceInstrumentedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun grantPermissions() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.executeShellCommand("pm grant ${context.packageName} android.permission.RECORD_AUDIO").close()
        automation.executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS").close()
    }

    @After
    fun stopService() {
        context.stopService(Intent(context, CaptureService::class.java))
        waitUntil { CaptureService.runningInstance == null }
    }

    @Test
    fun capturesOnStart_andMuteActuallyStopsCapture() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitUntil { CaptureService.runningInstance != null }
            val service = requireNotNull(CaptureService.runningInstance)
            waitUntil { service.controller.isCapturing }
            assertTrue(service.controller.isCapturing)
            assertFalse(service.controller.isMuted)

            toggleMute()
            waitUntil { service.controller.isMuted }
            assertTrue(service.controller.isMuted)
            assertFalse(service.controller.isCapturing)

            toggleMute()
            waitUntil { !service.controller.isMuted }
            assertTrue(service.controller.isCapturing)
        }
    }

    private fun toggleMute() {
        context.startService(Intent(context, CaptureService::class.java).setAction(CaptureService.ACTION_TOGGLE_MUTE))
    }

    private fun waitUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        throw AssertionError("condition not met within ${timeoutMs}ms")
    }
}
