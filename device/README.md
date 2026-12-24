# Device setup (rooted Pixel 7)

Root is a deliberate, documented choice (story #13), used only for the two reversible Magisk
modules below. Neither modifies a system partition permanently - both live under
`/data/adb/modules/` and can be disabled/removed in Magisk to restore stock behavior.

## `magisk-modules/a2dp_sink_enable`

Sets the runtime sysprop `bluetooth.profile.a2dp.sink.enabled=true` at boot. Enabling the A2DP
sink profile at all turned out to be this simple - no custom ROM or compile-time resource overlay
needed, despite that being the original assumption going in (see CLAUDE.md, story #14).

Install: copy the three files to `/data/adb/modules/a2dp_sink_enable/` on-device (as root) and
reboot.

## `magisk-modules/bt_focus_zygisk`

A Zygisk module that fixes the real blocker: A2DP sink pairs and the native stack starts
"streaming," but on a stock phone build nothing ever requests Android audio focus for a
remote-initiated stream, so decoded PCM never reaches the audio framework (silent "playback").
See CLAUDE.md's story #14 entry for the full root-cause chain. The fix: inject into
`com.google.android.bluetooth` via Zygisk and call
`AdapterService.deprecatedGetAdapterService().getA2dpSinkService().get().requestAudioFocus(null, true)`
directly, since that method only exists in-process with no Binder/AIDL exposure.

v2 gates every call on `A2dpSinkService.getConnectedDevices()` being non-empty, re-asserting
focus only while something is actually connected - v1 re-asserted unconditionally every 5s
forever, which stole audio focus from local apps' own playback with nothing even connected over
Bluetooth (story #26's "wake-word mic capture pauses local music" turned out to be this, not the
mic pipeline - see CLAUDE.md's story #14 entry).

Install: enable Zygisk in Magisk's own settings (reboot once for that to take effect), then copy
`module.prop` and `zygisk/arm64-v8a.so` to `/data/adb/modules/bt_focus_zygisk/` on-device (as
root) and reboot again. Magisk only re-reads a module's library at its own daemon startup, not
per Bluetooth-process-restart - a plain `svc bluetooth disable`/`enable` cycle is enough to test a
change, but picking up a newly-pushed `.so` needs a full device reboot.

### Rebuilding the `.so`

```bash
# Toolchain (reuses the same NDK pinned for rust/librespot-bridge):
NDK="$(find "$HOME/Library/Android/sdk/ndk" -maxdepth 1 -mindepth 1 2>/dev/null | head -1)"
NDK="${NDK:-/opt/homebrew/share/android-commandlinetools/ndk/29.0.14206865}"
CLANGXX="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android29-clang++"
# darwin-arm64 on Apple Silicon hosts without Rosetta

cd device/magisk-modules/bt_focus_zygisk/jni
"$CLANGXX" -std=c++17 -fPIC -shared -o ../zygisk/arm64-v8a.so module.cpp \
  -llog -static-libstdc++ -Wl,--build-id=sha1 -O2
```

`-static-libstdc++` is required, not optional: Zygisk loads module libraries into a restricted
linker namespace that doesn't have `libc++_shared.so` available (confirmed on-device - the
dynamically-linked first build failed with `dlopen failed: library "libc++_shared.so" not found`,
visible only in Magisk's own in-app Logs screen, not logcat). Statically linking libc++ removes
the dependency entirely; verify with `llvm-readobj --needed-libs` that only `libc.so`, `libdl.so`,
`liblog.so`, and `libm.so` remain.

`jni/zygisk.hpp` is Magisk's public Zygisk module API header (`native/src/core/zygisk/api.hpp`
upstream, MIT-style permissive license, header comment preserved) - vendored here rather than
fetched at build time, same reasoning as `rust/vendor/librespot-core`.
