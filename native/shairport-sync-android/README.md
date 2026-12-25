# shairport-sync on Android (story #25)

Cross-compiles [shairport-sync](https://github.com/mikebrady/shairport-sync) (classic
AirPlay/RAOP receiver) for `aarch64-linux-android`, with a real AAudio output
backend wired in, proving story #25's first two acceptance criteria. See
CLAUDE.md's AirPlay sections for the full spike/decision history and the
criterion 3 network blocker; this directory holds the actual build.

## Running it

```
./build.sh
```

Needs the Android NDK (set `ANDROID_NDK_HOME`, or it defaults to the location
`sdkmanager` already installs it at for this project) and Docker - Docker is used
only to run `autoreconf` on the two dependencies whose release tarballs don't ship a
pre-generated `configure` script (libconfig and shairport-sync itself); it never
touches the host's own installed software. The actual cross-compilation runs
directly on the host, using the NDK's own prebuilt clang.

Output: `/tmp/shairport-sync-android-build/shairport-sync` (override the build
directory with `BUILD_DIR`), plus the NDK's `libc++_shared.so`, which must be pushed
alongside it - the binary is dynamically linked against it and no stock Android
system provides it system-wide:

```
adb push /tmp/shairport-sync-android-build/shairport-sync /data/local/tmp/
adb push /tmp/shairport-sync-android-build/libc++_shared.so /data/local/tmp/
adb shell chmod 755 /data/local/tmp/shairport-sync
adb shell "LD_LIBRARY_PATH=/data/local/tmp /data/local/tmp/shairport-sync --version"
```

## What's here

- `patches/0001-android-cross-compile-support.patch` - two small upstream
  `configure.ac` fixes (Bionic has `clock_gettime`/`pthread_create` directly in
  `libc`, not in separate `librt`/`libpthread`) plus a `HOST_IS_ANDROID` automake
  conditional that pulls in the files below.
- `android_pthread_compat.c` / `.h` - **original code written for this project**,
  not copied from any other Android port. Bionic implements no POSIX thread
  cancellation at all (`pthread_cancel`, `pthread_setcancelstate`,
  `pthread_testcancel`, `PTHREAD_CANCEL_*`, `pthread_attr_setinheritsched` are all
  undeclared), which shairport-sync's own thread-shutdown model depends on
  throughout (`player.c`, `rtsp.c`, `common.c`, `activity_monitor.c`, ...). A prior
  Android port of shairport-sync has already solved this same problem, but its
  repository carries no license (checked: `"license": null` via the GitHub API, no
  `LICENSE` file), so its patches weren't available to reuse - see CLAUDE.md for the
  full reasoning. This is a from-scratch, cooperative, signal-interrupted
  compatibility layer instead:
  - `pthread_create` is redirected (`#define`, forced in via `--include`) through a
    trampoline that registers each thread in a small table, so `pthread_cancel`
    issued against one thread's `pthread_t` from another can find it.
  - `pthread_cancel` sets a per-thread flag and sends a dedicated realtime signal
    (`SIGRTMIN + 5`) purely to interrupt whatever blocking syscall the target thread
    is in; the signal handler does nothing else.
  - `pthread_testcancel` checks that flag and calls the real `pthread_exit` when
    it's set - cancellation is cooperative/deferred (matching
    `PTHREAD_CANCEL_DEFERRED`, which is all shairport-sync needs), not
    asynchronous.
  - `pthread_cond_wait` is also redirected: it's a designated POSIX cancellation
    point on a real implementation, but Bionic's has no such hook, and a thread
    parked in one never reaches a `pthread_testcancel()` call on its own. Replaced
    with a short (100ms) polling loop around the real `pthread_cond_timedwait`,
    testing cancellation each time around - this matches the realistic call sites
    for `pthread_cond_wait` in shairport-sync's own source, which already wrap it in
    a `while (!predicate)` loop as POSIX requires anyway (spurious wakeups are
    always permitted), not a bare single call.
  - Verified both independently (`test_shim.c`, a standalone program exercising a
    thread blocked in each of `nanosleep`+`pthread_testcancel` and
    `pthread_cond_wait`, run for real on the Pixel 7) and inside shairport-sync
    itself: a real `SIGTERM` correctly unwinds both the RTSP listener thread (via
    `pthread_cancel`+`pthread_testcancel`) and the activity-monitor thread (via the
    `pthread_cond_wait` path) through their `pthread_cleanup_push` handlers, down to
    shairport-sync's own `"normal exit"` log line - confirmed on-device, not just by
    reading the code.
- `patches/0002-add-aaudio-backend.patch` - registers the new `audio_aaudio.c`
  backend the same way upstream registers `audio_ao.c`: a `--with-aaudio`
  `configure.ac` flag (`AC_CHECK_LIB([aaudio], ...)` against the NDK's prebuilt,
  per-API-level `libaaudio.so` stub - no `dlopen` needed since every function this
  backend uses has been available since API 26), a `Makefile.am` conditional, and
  the `extern`/registration lines in `audio.c`.
- `audio_aaudio.c` - **original code written for this project**, implementing
  shairport-sync's `audio_output` plugin interface (`audio.h`) against Android's
  AAudio API. Modelled structurally on shairport-sync's own `audio_ao.c` (its
  simplest "real" backend): `get_configuration`/`configure` negotiate 16-bit PCM
  (the only format AAudio guarantees at API 26 - 24/32-bit need API 31) via
  `search_for_suitable_configuration`, the stream opens lazily on first `play()`,
  `AAudioStream_write` is a blocking call wrapped in
  `pthread_setcancelstate(PTHREAD_CANCEL_DISABLE, ...)` (matching `audio_ao.c`'s own
  pattern, so a cancel can't land mid-write), and `delay()` is implemented for
  real (unlike `audio_dummy.c`/`audio_ao.c`, which leave it `NULL`) via
  `AAudioStream_getTimestamp` + `getFramesWritten`, so AirPlay sync has something
  real to work with.
- `build.sh` - fetches shairport-sync 5.9 and its three dependencies that don't ship
  Android packages (popt, mbedtls, libconfig), applies both patches and the shim/
  backend files above, and cross-compiles everything for `aarch64-linux-android` at
  API 26 (this project's `minSdk`) with both `--with-aaudio` and `--with-dummy`
  (so `-o dummy` is still available as a fallback at runtime).
- `test_shim.c` - the standalone pthread-cancellation verification program
  described above; not part of the shairport-sync build itself.
- `test_aaudio_backend.c` - links directly against `audio_aaudio.c` and drives its real
  `init`/`configure`/`play`/`delay`/`stop`, with small stand-ins for the shairport-sync
  pieces it calls into (`config`, `warn`/`debug`/`parse_audio_options`,
  `search_for_suitable_configuration`) - see its own top comment for the exact build
  command. Catches bugs in the backend itself, not just in AAudio's builder/write calls (its
  predecessor, `test_aaudio.c`, reimplemented those separately and so couldn't). Run for real
  on the Pixel 7: init/configure/play all succeeded, `delay()` returned a sane buffered-frame
  count via the backend's own `getFramesWritten`/`getFramesRead` arithmetic, `stop()` cleaned
  up without error - the same AAudio call sequence and real audible ~2s 440Hz tone the original
  version demonstrated, now through the actual plugin code path. Not part of the
  shairport-sync build itself.

## Build choices worth knowing about

- **ALAC decoder: Hammerton, not FFmpeg** (`--with-hammerton --without-ffmpeg`).
  FFmpeg is shairport-sync's own recommended default, but it's a large additional
  cross-compile; Hammerton's decoder is bundled directly in shairport-sync's source
  (`alac.c`), zero extra dependencies. Upstream flags both the bundled Hammerton and
  the external Apple ALAC decoders as "deprecated for security reasons, consider
  FFmpeg instead" - this was a deliberate choice to prove cross-compilation now, not
  a verified-safe production decision. **Revisit before shipping real AirPlay
  audio**: either cross-compile FFmpeg too, or get an explicit sign-off that
  Hammerton's decoder is acceptable for this project's threat model.
- **mDNS backend: tinysvcmdns**, a self-contained responder already vendored in
  shairport-sync's own source tree - no Avahi/dns_sd daemon exists on Android to
  depend on. This is also almost certainly *not* the right long-term choice: a real
  Android build should register its AirPlay service through `NsdManager` (the way
  Android apps are meant to advertise services) rather than tinysvcmdns opening its
  own raw multicast socket - that integration is follow-on work (JNI bridge), not
  attempted here.
- **Audio backend: AAudio** (`--with-aaudio`, `audio_aaudio.c`), with `dummy` also
  built in as a fallback. Criterion 2 is proven via `test_aaudio.c` (see above) -
  a real, audible tone played through the exact AAudio call sequence the backend
  uses, with zero underruns. Not yet wired into a JNI bridge/foreground service
  the way `rust/librespot-bridge` wraps librespot - that's follow-on work once
  there's a real AirPlay session to drive it (see the criterion 3 blocker below).

## Criterion 3 blocker: AP/client isolation on this Wi-Fi network

Criterion 3 ("a Mac's AirPlay output menu shows the phone and audio plays") needs
the Mac and the phone to actually reach each other over the LAN - mDNS discovery,
then an RTSP/RTP connection. Tested live on this Wi-Fi network (both devices
confirmed on the same subnet, `10.24.0.0/20`) and they **cannot reach each other
at all**: `ping` from the Mac to the phone times out, and `ping` from the phone
back to the Mac gets `Destination Host Unreachable`, in both directions,
repeatably. This is basic unicast ICMP failing, not just multicast - a strong
signal of AP/client isolation on the router (a common setting that still lets
every client reach the gateway/internet while blocking client-to-client traffic
entirely), not a code bug. `tinysvcmdns` vs. `NsdManager` makes no difference
here; neither can cross a network that blocks the traffic outright.

**Needs from Aditya**: either disable client/AP isolation on this network's
router (if it's his to configure), or connect both the Mac and the Pixel to a
different network that doesn't isolate clients from each other, so this can
actually be tested live.
