# HeySahu — progress

**Status:** Step 11 implementation complete on 29 Oct 2026; stopped for review before Step 12. Team test version 0.9.0-test is preserved. Device acceptance testing remains pending.

## Steps

| Step | Status | Commit(s) | What it added |
|---|---|---|---|
| 1 | Done | `28d41e5` | Project scaffold (Kotlin, Compose, Material3) and the first animated "Sahu Core" UI |
| 1b | Done | `951b268` | Home screen redesign to match the mockup: robot with drawn face, cards, mic, bottom nav |
| 2 | Done | `7b6978a`, `630818b` | compileSdk/targetSdk 36, AGP 9.5 / Gradle 9.8.2 / Kotlin 2.4.21, release signing via keystore.properties |
| 3 | Done | `0d831bf` | Offline wake words "Hey Sahu" / "Sahana" (sherpa-onnx keyword spotting, microphone foreground service) |
| 4 | Done | `88fcca2`, `2dea2f1` | Offline speech recognition + VAD, tap-to-talk, read-back reply, real mic level on the robot |
| 5 | Done | `f1634bc` | On-device LLM brain (LiteRT-LM + Gemma 4 E2B), streaming speech, tap to cancel |
| 6 | Done | `945c798` | Natural offline voices (Kokoro / Piper via sherpa-onnx), Android TTS fallback |
| 7 | Done | `9459ccd`, `2af15ba` | Consent-based local memory + chat history; app icon, splash and intro (7b) |
| 8 | Done | `0ff6ffe` | Device actions with LOW / MEDIUM / HIGH risk levels, confirm card, rule parser + function calling |
| 9 | Done | `00423f6` | Cloud brain tiers (OpenRouter free models, Sahu Cloud), encrypted keys, on-device fallback |
| 10 | Done | `15511ab` | Companion personality, emotion-aware robot, follow-up listening, "Plan my day", crisis support |
| 11 | Pending | — | Onboarding, settings and polish |
| 12 | Pending | — | — |

Other commits: `37a62d5` (git-ignore local model files), plus the 0.9.0-test build commit (version, "Share test log",
TESTING.md, this file).

## Known open items

- No real-phone acceptance test has been performed. `adb devices -l` listed no attached devices/emulators.
- Model URLs and SHA-256 hashes remain centralized TODO placeholders in `ModelCatalog.kt`, awaiting your hosting.
  Downloads explain why they are disabled. Debug adb installation remains available. Download/resume/foreground
  scheduling needs an end-to-end test once hosting is supplied; helper tests do not prove network integration.
- adb installations are checked for readable, plausible-size brain files / required nonempty voice assets, but do not
  have a trusted hosting hash. Actual model compatibility and successful JNI initialization require a phone test.
- Release keystore creation and Play closed testing (12 testers, 14 days) remain pending. No release key was created.
- Unsupported/unknown countries now use the generic local-emergency/trusted-person guidance and helpline directory,
  rather than an India number. The existing India entry is preserved.

## Step 11 completion and verification

Continued the existing `wip/step-11` commits, integrating `main`'s newer `dfc8366` test-build commit into this branch.
Version values, Share test log, TESTING.md and the progress history are retained. Main was not modified or pushed.
The completion commit retains both histories; Step 12 has not started.

Implemented/reviewed:

- Six-step first-launch onboarding: robot introduction, optional name saved only with consent on completion,
  microphone/notification explanations, device-tier setup, live wake demo, OEM battery guidance with Android fallback.
  Denial does not block Next; Back restores saved UI input; skipping is offered after the explanatory steps.
  Demo cleanup covers leaving the step and backgrounding, with explicit keep-listening consent.
- WorkManager model manager: unmetered network by default, Range resume validation, SHA-256 verification, progress,
  free-space checks, cancellation, partial-download removal and installation/deletion serialization. Extraction uses
  staging, path traversal and size guards, cancellation checks and required-asset validation before publication.
- Settings for brain/providers, voice/speed, wake/sensitivity, follow-up, memory sharing, model storage, JSON export,
  delete-all-data, version and licenses. Model/voice availability refreshes after managed installs and deletions.
- Nunito, cyan-white idle glow and double mic ring. Robot/status semantics, labeled switches/sliders, wrapping
  radio choices and minimum 48dp settings/onboarding controls. Scrollable settings/onboarding support larger fonts.
- Memory edits/deletions clear retained conversation and unload cached personal context; exact fact/history
  snapshots replace the old subset/last-turn cache check. Voice memory commands can finish their own confirmation.
- Routing checks model installation and observed runtime failures as well as hardware tier. Auto can choose a
  configured cloud provider without an installed/usable local model; unavailable routes provide setup guidance.
- Delete-all-data stops the active pipeline and WorkManager jobs, clears pending action/memory confirmations,
  conversation/context, UI personal state, cached logs, saved provider keys, persistent memories/chats and preferences.
  Downloaded models remain; copies exported outside the app are user-owned and remain outside this reset.
- Recoverable model/JNI failures are handled at operation boundaries with setup/fallback feedback. Coroutine
  cancellation propagates. The global uncaught-exception recovery handler was removed. Native signal/process
  crashes cannot be reliably recovered from Kotlin.

Toolchain used (no secrets read or printed):

```powershell
$env:JAVA_HOME='C:\Users\saiva\.heysahu-toolchain\jdk\jdk-17.0.20.1+1'
$env:GRADLE_USER_HOME='C:\Users\saiva\.gradle'
.\gradlew.bat assembleDebug testDebugUnitTest --console=plain
```

Final result: **BUILD SUCCESSFUL in 34s**, 51 tasks (10 executed, 41 up-to-date).
**93 tests in 19 suites; 0 failures, 0 errors, 0 skipped.** Includes focused regressions for missing-model routing,
removed/edited facts, changed earlier history, retained chat invalidation, and incomplete model installations.
`git diff --check` passed. Gradle reports existing deprecated-feature use before Gradle 10.

APK: `app/build/outputs/apk/debug/app-debug.apk`, **167,555,604 bytes** (about 159.8 MiB).
Local verification log: `dist/step11-final-build.log` (ignored build artifact).

Automated verification covers compilation, the complete debug JVM/Robolectric suite, Room memory behavior and pure
routing/model-file helpers. Onboarding denial/skip/back/demo paths and accessibility were source-reviewed, not
instrumented UI tested. A real phone must verify permission denial/permanent denial, activity recreation/background
cleanup, audible wake detection, TalkBack navigation, 200% font layout, OEM battery screens, real native inference and
voice playback, delete/reset during active work, and download resume/cancel/storage pressure once hosting is configured.

## Step 11 prompt



## Step 12 prompt
