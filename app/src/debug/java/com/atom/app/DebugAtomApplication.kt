package com.atom.app

import android.app.Application
import android.os.FileObserver
import com.atom.app.secrets.ApiKeyStore
import java.io.File

/**
 * Debug-build-only (wired in purely through the debug manifest's android:name override on
 * <application> - absent, not just inert, from a release build). Watches for a file dropped via
 * `adb shell run-as com.atom.app` and seeds its contents into ApiKeyStore, then deletes it.
 *
 * There's no in-app settings UI for this key yet (see CLAUDE.md), and it's far too long to type
 * accurately on a phone keyboard. An earlier version of this used an exported BroadcastReceiver
 * instead, triggered via `adb shell am broadcast` - review correctly flagged that any other app
 * on the device could also send that broadcast and overwrite the stored key. `run-as` has no such
 * exposure: it's only reachable through an already-authorized adb shell, never from another
 * installed app, so there's nothing here for a manifest permission to protect in the first place.
 *
 * echo "sk-..." | adb shell run-as com.atom.app dd of=/data/data/com.atom.app/files/debug_seed_api_key.txt
 *
 * (not `sh -c 'cat > ...'` with a relative path - on this device that silently fails with
 * "Permission denied" under run-as, for reasons that didn't show up as an SELinux denial in
 * logcat; `dd` with an absolute path reliably works where shell redirection doesn't.)
 */
class DebugAtomApplication : Application() {
    private val seedFile by lazy { File(filesDir, SEED_FILE_NAME) }

    // The File-based FileObserver constructor needs API 29; minSdk here is 26, so this uses the
    // older path-based one instead (deprecated, but still fully functional).
    @Suppress("DEPRECATION")
    private val observer by lazy {
        object : FileObserver(filesDir.path, CLOSE_WRITE) {
            override fun onEvent(event: Int, path: String?) {
                if (path == SEED_FILE_NAME) seedIfPresent()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        seedIfPresent() // in case the file was dropped before this process ever started watching
        observer.startWatching()
    }

    private fun seedIfPresent() {
        if (!seedFile.exists()) return
        val key = seedFile.readText().trim()
        seedFile.delete()
        if (key.isNotEmpty()) ApiKeyStore(this).openAiApiKey = key
    }

    companion object {
        private const val SEED_FILE_NAME = "debug_seed_api_key.txt"
    }
}
