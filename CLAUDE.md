# Atom

Smart speaker built from scratch on a spare Pixel 7.

Prototype mode: false

(`true` while building a prototype or hackathon entry: review findings other than Critical go to
the follow-up story instead of being fixed. Set it back to `false` when the code is meant to last.)

## Decisions

Settled choices, so nobody re-researches them. Add to this as decisions are made.

- Runtime: Kotlin 2.2.21 on the JVM 17 toolchain, compiled with Android Gradle Plugin 9.5.3 and Gradle 9.9.4 (the wrapper's pinned version). AGP 9 folds Kotlin support in directly — there's no separate `org.jetbrains.kotlin.android` plugin, only `org.jetbrains.kotlin.plugin.compose` for the Compose compiler.
- Stack: native Android app, single foreground service, Jetpack Compose UI (no XML layouts). `compileSdk`/`targetSdk` 35, `minSdk` 26. Single `:app` module; split into Gradle modules only if build times or layering actually demand it.
- AGP is pinned at 9.5.3 deliberately, not an earlier 9.x: it's the first AGP 9 release whose `aapt2` ships a native `linux_arm64` build (Maven classifier `linux_arm64`; AGP 8.x and AGP 9.0-9.4 only have `linux`, i.e. x86_64). Without it, `processDebugResources` fails under Rosetta/QEMU emulation on an arm64 Linux CI runner (the symptom: `rosetta error: failed to open elf at /lib64/ld-linux-x86-64.so.2`). Re-check this (`curl` the `aapt2-<version>-linux_arm64.jar` URL under `dl.google.com/android/maven2/com/android/tools/build/aapt2/`) before ever downgrading AGP.
- Build: Gradle via the wrapper only (`./gradlew ...`). No Android Studio; the Mac has `sdkmanager` and `adb` from the command-line tools (`$ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`) and Gradle itself (for regenerating the wrapper) via Homebrew.
- CI's `test` job runs on a plain `eclipse-temurin:17-jdk-jammy` image (multi-arch, pinned by its manifest-list digest) and installs the Android SDK itself via `sdkmanager`, rather than a prebuilt Android+JDK image: no third-party image combines a matching JDK with an arm64 build of the exact SDK versions this project needs, and this GitLab instance's container registry isn't configured (so we can't push a custom-built one either — `container_registry_enabled` is true at the project level but there's no registry backend; `registry_external_url` is commented out in `gitlab.rb` and no registry container runs). The cmdline-tools zip is deliberately pinned to build 13114758 (cmdline-tools 19.0), not `;latest`: newer builds replace `sdkmanager` with a native "Android CLI" binary that's also amd64-only and fails the same way.
- No root in Phases 1-3, so the phone can still serve as a backup. Root is a separate decision in Phase 4 (story 13).
- Processing is hybrid: wake word detection runs on the phone; speech-to-text, the LLM and voice synthesis run in the cloud, each behind an interface (e.g. `SpeechToText`, `TextToSpeech`) so a local/on-device implementation can replace it later without touching callers.
- Secrets: API keys are entered in the app and stored encrypted via the Android Keystore. They never go in the repo, the APK, or the logs. (No `.env` — this is a mobile app, not a server process.)
- No audio leaves the phone before the wake word fires.
- Visual design is original: no film imagery, no Spotify logo in the orb. Spotify green is used only as an accent while music plays.
- Google Cast is out of scope (receivers need a Google-signed certificate).
- Coverage: unit tests produce JaCoCo XML (`app/build/reports/jacoco/jacocoDebugReport/jacocoDebugReport.xml`). SonarQube reads that JaCoCo XML directly (`sonar.coverage.jacoco.xmlReportPaths`); GitLab's own MR coverage view needs Cobertura, so CI converts with `scripts/jacoco_to_cobertura.py` rather than feeding GitLab the JaCoCo file directly.
- Device checks (criteria marked **[device]**) run from the Mac over `adb`, since the GitLab CI runner can't see the Pixel over USB. Never tick a **[device]** criterion from unit tests alone.
- SonarQube's quality gate excludes `**/*Service.kt`, `**/*Activity.kt` and `**/Mic*Source.kt` from its coverage requirement (`sonar.coverage.exclusions` in `.gitlab-ci.yml`). Those are thin Android-framework shells verified by instrumented/device tests, which don't feed JVM coverage; without the exclusion, "coverage on new code" fails on every story that adds one (as it did right after story 2 merged, on `main` pipeline #136). The exclusion only affects the coverage *ratio*, not analysis - they're still linted for bugs/smells. Extend this list by naming convention when a new device-only shell class needs it, rather than fighting the gate per-story.
- Wake word (story 3): a stock [openWakeWord](https://github.com/dscripka/openWakeWord) model ("alexa" - chosen because it's the one with a public ground-truth test clip in that repo; "hey_jarvis" was the other stock option but has none), ported to Kotlin via `ai.onnxruntime` (`com.microsoft.onnxruntime:onnxruntime-android` in the app, the desktop `onnxruntime` artifact for JVM unit tests - see the `testImplementation` exclude in `app/build.gradle.kts`, needed because both publish the same `ai.onnxruntime.*` classes). The three ONNX models (melspectrogram, embedding, classifier) are bundled as assets under `app/src/main/assets/wakeword/`.
  - **Pretrained model license**: CC BY-NC-SA 4.0 (non-commercial), separate from openWakeWord's own Apache-2.0 code license - see `app/src/main/assets/wakeword/NOTICE.md`. Fine for personal use on Aditya's own phone; blocks any public release of the app as-is without either his explicit sign-off on the NC terms, or replacing these with custom-trained models (story 12).
  - `WakeWordDetector`'s streaming buffer algorithm (chunk/context/window/step sizes, the noise warm-up, zeroing the first 5 predictions) was reverse-engineered from openwakeword's own `utils.py`/`model.py`, not guessed - and validated with a from-scratch Python reimplementation against openwakeword's own reference package and test clips before porting to Kotlin, since a subtly wrong port would just silently fail to detect rather than erroring. Re-derive it the same way (don't guess buffer sizes) if these models ever get swapped.
  - **Always pass `SessionOptions` with `setInterOpNumThreads(1)`/`setIntraOpNumThreads(1)` to every `ai.onnxruntime` session** (see `lightweightSessionOptions()` in `WakeWordDetector.kt`), matching openwakeword's own Python session config. Without it, ONNX Runtime's default thread pool made continuous 80ms-cadence inference burn ~300% CPU on the Pixel 7; with it, steady state is ~30%. Measured with `adb shell top`, not benchmarked formally - revisit if a later story needs a real power/thermal budget (story 17 is the first one that actually measures this).
  - `WakeWordSettings` has no caller yet (no settings screen exists in Phase 1/2 of the backlog) - it's forward infrastructure for "the detection threshold is configurable", ready for whichever future story adds a settings UI.

## Conventions

- Work is tracked as stories on the GitLab board; branches are `N-short-slug`, commits end `Refs #N`.
- Every change has tests. Run `scripts/check` before pushing: it runs pre-commit, then `./gradlew testDebugUnitTest lintDebug`, and prints one line.
- Edited files are tidied automatically (a hook runs the pre-commit fixers on them), so don't reformat by hand.
- Keep functions small and named for what they do; no dead code or commented-out code.
- Package root: `com.atom.app`. Application ID: `com.atom.app`.
- Android Lint (`./gradlew lintDebug`) is the enforced lint tool; it runs in CI and fails the pipeline on findings. It doesn't run in the local pre-commit hook (too slow to pay the Gradle daemon cost on every commit) — `scripts/check` runs it instead, right before a push.
- Prefer interfaces for anything that talks to the network or the cloud (`SpeechToText`, `TextToSpeech`, the LLM agent, Home Assistant, Spotify), each with a fake/test double, so the tool-calling loop and UI are unit-testable without live calls.
- Instrumented/device tests live under `app/src/androidTest`; they need the Pixel connected over `adb` and don't run in CI. JVM unit tests (`app/src/test`) run in CI; they're what `testDebugUnitTest` and coverage cover.
