# Atom

A smart speaker, built from scratch on a spare Pixel 7. No Google Assistant, no Alexa — just
a custom wake word, a cloud LLM agent, and a phone that's rooted and repurposed as dedicated
hardware.

Say "hey atom", ask for something, and it listens, thinks, and talks back — with enough of a
follow-up conversation to not need the wake word again mid-exchange, and enough awareness of
its own voice to let you interrupt it.

## What it does

- **Wake word**: a custom-trained "hey atom" model (own training pipeline, not the stock
  openWakeWord classifiers), running fully on-device via ONNX Runtime. No audio ever leaves the
  phone before it fires.
- **Conversation**: speech-to-text (Whisper) → an LLM agent (OpenAI chat-completions, with tool
  calling) → text-to-speech, spoken back through the phone's own speaker. The agent asks a
  clarifying question instead of guessing when it's missing something it needs, and keeps
  listening for the answer without a second wake word.
- **Barge-in**: acoustic echo cancellation means you can talk over Atom's own reply or over music
  and it still hears you — no need to wait it out.
- **Timers and alarms**: set, list, cancel; a ringing timer can be silenced by just saying "stop",
  no wake word required.
- **Calendar**: read-only "what's on today" / "when's my next event", including correct handling
  of all-day events across time zones.
- **Music**: local playback control, plus a from-scratch Rust/JNI bridge embedding `librespot`
  for Spotify Connect (cross-compiled for `aarch64-linux-android`). Spotify's own server-side
  policy currently blocks new "eSDK v1"-class devices from fetching playback keys, so Connect
  and control work but audio playback itself doesn't — a known upstream limitation, not a bug
  here.
- **AirPlay receiver** and **Bluetooth A2DP sink** (speaker mode), the latter needing a small
  Zygisk module to work around a focus-request method with no public Binder interface.
- **Visual display**: a Compose-based animated orb and clock screen, plus a custom boot
  animation overlay — all original visual design, no borrowed branding.

## Why it's rooted

Root (via Magisk) is a deliberate, later decision, not a default — see `CLAUDE.md`'s "Root"
section for the full reasoning. Two features need it: the custom boot animation (overlaying a
read-only system partition) and the Bluetooth sink audio-focus fix (calling an internal system
method with no public interface). Everything else runs unprivileged.

## Architecture

Native Android app (Kotlin, Jetpack Compose, no XML layouts), one foreground service, single
`:app` module. Processing is hybrid: wake word detection is the only thing that runs on-device;
speech-to-text, the LLM, and voice synthesis all run in the cloud (OpenAI), each behind a small
interface so a local/on-device implementation could replace any of them later.

Decisions, gotchas, and the reasoning behind non-obvious fixes are tracked as they're made in
[`CLAUDE.md`](CLAUDE.md) — it's the project's running design log, not just AI tooling config.

## Building and running

Requires a real Android phone (minSdk 26) connected over `adb` — there's no emulator path, since
the whole point is real mic/speaker hardware and echo cancellation.

```
./gradlew :app:installDebug   # build and install
./gradlew test                # unit tests (plain JVM, no device needed)
./gradlew :app:connectedDebugAndroidTest   # instrumented tests (needs the device)
```

API keys (OpenAI) are entered on-device and stored encrypted via the Android Keystore — they
never live in this repo, the APK, or the logs. See `ApiKeyStore.kt` and, for debug builds only,
the seeding mechanism in `DebugAtomApplication.kt`.

Rust/JNI bridge build instructions: [`rust/README.md`](rust/README.md). Magisk module sources
and recovery steps: [`device/README.md`](device/README.md).

## Status

A personal project, built and run on one specific phone — not a general-purpose build target or
a polished public release. Development is tracked story-by-story on a local Kanban board; see
`CLAUDE.md` for the full decision history, including what's spiked, what's blocked, and why.
