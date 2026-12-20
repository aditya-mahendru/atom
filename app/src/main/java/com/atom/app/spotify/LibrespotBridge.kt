package com.atom.app.spotify

import android.content.Context

/**
 * Thin JNI wrapper over the `librespot-bridge` Rust crate (`rust/librespot-bridge`) -
 * [nativeStart] blocks (on whatever thread calls it - never call this from the main thread) until
 * this device is chosen from Spotify's device list, then runs the Connect session until
 * [nativeStop] is called. The native side needs [context] passed in directly so it can call
 * `ndk_context::initialize_android_context()`: cpal's Android audio backend needs the
 * JavaVM/Context that way to open an output stream at all - nothing does this on its own.
 */
object LibrespotBridge {
    init {
        System.loadLibrary("librespot_bridge")
    }

    external fun nativeStart(context: Context, deviceName: String): Boolean
    external fun nativeStop()
}
