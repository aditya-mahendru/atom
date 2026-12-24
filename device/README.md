# Device setup (rooted Pixel 7)

Root is a deliberate, documented choice (story #13), used only for the three reversible Magisk
modules below. None of them modifies a system partition permanently - all three live under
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

## `magisk-modules/boot_animation`

Overlays `/product/media/bootanimation.zip` and `/product/media/bootanimation-dark.zip` with
design/atom-display-prototype.html's own boot scene (`demoBoot()`: the particle orb gathering,
"Atom" fading in, 5.2s) - `module.prop` + `system/product/media/` for the file overlay itself,
plus a `service.sh` (`resetprop ctl.restart bootanim`): non-`/system` partitions (like `/product`)
mount via Magisk's post-fs-data script, which finishes well after `bootanim` has already started
reading the (at that point still-stock) file on this device - confirmed via `dmesg` timestamps,
`bootanim` starting at ~2.2s into boot vs. the mount finishing at ~3.5s. `service.sh`'s
`late_start service` stage runs at ~4.7s, comfortably before `bootanim` naturally exits at ~9.9s,
so restarting it there makes it replay with the overlay already in place.

**Module layout note:** files that should land in `/product` (or `/vendor`, `/system_ext`, `/odm`)
go under the module's own `system/product/...` - Magisk's docs: "place them under system/vendor,
system/product, and system/system_ext respectively... Magisk will transparently handle whether
these partitions are in a separate partition or not." A top-level `product/` folder in the module
(the first attempt here) is silently ignored - confirmed live: `/data/adb/modules/` showed the
module installed with its files present, but `/proc/mounts` showed no overlay on `/product` at
all and the live file was still stock-sized after a reboot.

**Why `/product/media`, not `/system/media`:** AOSP's `BootAnimation.cpp` checks, in order, an
APEX path, then `/product/media/bootanimation(-dark).zip`, then `/oem/media/`, then
`/system/media/` - the first *readable* file wins, the rest are never even looked at. This
device's Pixel build already ships real files at `/product/media/` (both the light and dark
variant - `ro.boot.theme` picks which, `1` means dark on this device), so a `/system/media/`-only
overlay (the first attempt here) silently lost to the higher-priority partition and the stock
animation played on reboot despite a seemingly-successful module install. Overlaying both
`/product/media/bootanimation.zip` and `bootanimation-dark.zip` covers either theme.

**Recovery steps (read before installing, not after):** a malformed or missing
`bootanimation.zip` is a cosmetic failure, not a boot blocker - `/system/bin/bootanimation` skips
straight to a blank screen and normal boot proceeds regardless, so this is a low-risk module to
begin with. If anything still looks wrong after installing it:
1. Normal case - the device still boots fine: open the Magisk app, disable or remove
   `Atom Boot Animation`, reboot. Stock behavior returns immediately.
2. No Magisk app access for some reason: `adb shell rm -rf /data/adb/modules/boot_animation` (as
   root) then reboot - Magisk mounts modules fresh from `/data/adb/modules/` at every boot, so
   deleting this directory is equivalent to removing the module, with no system-partition
   involvement to undo.
3. Last resort, if the device won't boot far enough for `adb` to attach at all (not expected from
   a media-asset-only module, but documented for completeness): boot into Magisk's own Safe Mode
   (hold Volume Down during boot on this device) to disable every Magisk module for that boot,
   confirm the device comes up, then use option 1 or 2 to remove this module specifically.

Install: an ADB root shell on this device grants uid=0 but a restricted `u:r:magisk:s0` SELinux
context that can't write under `/data/adb/modules` directly, so install through the Magisk app
itself instead, which elevates cleanly from its own trusted process - build a flashable module
zip (`module.prop` at the zip root plus `system/`), push it to `/sdcard/Download/` with `adb
push`, then on-device: Magisk app -> Modules -> Install from storage -> pick the zip -> reboot.

### Regenerating `bootanimation.zip`

Source frames are rendered from `design/atom-display-prototype.html` itself via headless
Chromium (Playwright), not drawn separately, so the boot scene always matches whatever the
prototype's own CSS/JS boot scene currently looks like:

```bash
cd device/boot-animation
npm install --no-save playwright
npx playwright install chromium
node export-frames.js   # -> frames/part0000.png .. part0155.png (156 frames, 1080x2400, 30fps, 5.2s)
pngquant --quality=70-95 --speed 1 --ext .png --force frames/*.png  # ~79MB -> ~20MB, no visible banding
./pack.sh                # -> bootanimation.zip (desc.txt + part0/, stored not deflated)
cp bootanimation.zip ../magisk-modules/boot_animation/system/product/media/bootanimation.zip
cp bootanimation.zip ../magisk-modules/boot_animation/system/product/media/bootanimation-dark.zip
```

`export-frames.js` launches Chromium with `--force-color-profile=srgb` - without it, headless
Chromium on macOS tags screenshots with a color profile most viewers (including this one) misread
as plain sRGB, washing the design's deliberately dark theme out to near-white despite
`getComputedStyle` already reporting the correct background color. It captures continuously as
fast as the browser allows for the scene's 5.2s duration, then resamples to exactly 30fps,
rather than pacing screenshots at fixed intervals - `demoBoot()`'s own 5200ms cutoff runs on real
wall-clock time regardless of how long each screenshot takes, so pacing off the capture loop's
own speed would drift out of sync with the page's actual animation state over many frames.

`desc.txt`'s `c 1 0 part0` line (AOSP's `cmds/bootanimation/FORMAT.md`): a `c` part always plays
to completion exactly once, regardless of when boot itself finishes - the right choice for a
deliberate ~5s branding moment, not a throwaway loading spinner that should get cut short. Frames
must be added to the zip in sequential order (`pack.sh` does this explicitly via a sorted glob,
since plain `zip -r`'s directory-traversal order is filesystem-dependent, not sorted) - FORMAT.md
states this as a requirement, not just a convention.
