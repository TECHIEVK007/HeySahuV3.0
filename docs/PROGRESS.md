# HeySahu — progress

**Status:** Step 12 preparation finished on 29 Oct 2026; signing, screenshots and device acceptance remain blocked. Not ready to publish.

## Steps

| Step | Status | Commit(s) | What it added |
|---|---|---|---|
| 1 | Done | `72cb971` | Project scaffold (Kotlin, Compose, Material3) and the first animated "Sahu Core" UI |
| 1b | Done | `a9bddff` | Home screen redesign to match the mockup: robot with drawn face, cards, mic, bottom nav |
| 2 | Done | `a56206d`, `ec6a669` | compileSdk/targetSdk 36, AGP 9.5 / Gradle 9.8.2 / Kotlin 2.4.21, release signing via keystore.properties |
| 3 | Done | `41b6ddf` | Offline wake words "Hey Sahu" / "Sahana" (sherpa-onnx keyword spotting, microphone foreground service) |
| 4 | Done | `73f4ba6`, `b26d075` (4b) | Offline speech recognition + VAD, tap-to-talk, read-back reply, real mic level on the robot |
| 5 | Done | `7b9f8c0` | On-device LLM brain (LiteRT-LM + Gemma 4 E2B), streaming speech, tap to cancel |
| 6 | Done | `154edbb` | Natural offline voices (Kokoro / Piper via sherpa-onnx), Android TTS fallback |
| 7 | Done | `bd1caf1`, `927de4e` (7b) | Consent-based local memory + chat history; app icon, splash and intro (7b) |
| 8 | Done | `719f1ec` | Device actions with LOW / MEDIUM / HIGH risk levels, confirm card, rule parser + function calling |
| 9 | Done | `c807529` | Cloud brain tiers (OpenRouter free models, Sahu Cloud), encrypted keys, on-device fallback |
| 10 | Done | `4cd16c3` | Companion personality, emotion-aware robot, follow-up listening, "Plan my day", crisis support |
| 11 | Complete; device review pending | `704b5e1`, `6a6bb49`, `d3df646`; merged `ca62e95` | Onboarding, settings, model manager, accessibility and context/routing fixes |
| 12 | Prepared; release blocked | `83d4b81`; merged `7046e30` | R8/signing guards, release privacy, Play drafts and graphics; see below |
| V2 fix | Done; device acceptance pending | `94fb4f5`; merged `876d107` | Onboarding bugfix pass (see V2 audit below) |
| Sahu Cloud proxy | Done; not deployed | this commit | Cloudflare Worker in `server/sahu-cloud-worker` (OpenRouter free models, primary + fallback, Durable Object limits per install and global); built in to the app as the default cloud brain via `local.properties` |

Other commits: `86efcac` (git-ignore local model files), plus the 0.9.0-test build commit `dfc8366` (version, "Share test log",
TESTING.md, this file).

## Known open items

- No real-phone acceptance test has been performed. `adb devices -l` listed no attached devices/emulators.
- Model URLs and SHA-256 hashes remain centralized TODO placeholders in `ModelCatalog.kt`, awaiting your hosting.
  Downloads explain why they are disabled. Debug adb installation remains available. Download/resume/foreground
  scheduling needs an end-to-end test once hosting is supplied; helper tests do not prove network integration.
- adb installations are checked for readable, plausible-size brain files / required nonempty voice assets, but do not
  have a trusted hosting hash. Actual model compatibility and successful JNI initialization require a phone test.
- Release keystore creation and Play closed testing (12 testers, 14 days) remain pending. No release key was created.
- Sahu Cloud is deployed at `https://sahu-cloud.saivamsikrishna-2023.workers.dev` (29 Oct 2026). Builds include it when
  `local.properties` has `SAHU_CLOUD_URL` and `APP_TOKEN` (see `server/sahu-cloud-worker/DEPLOY.md`); 0.9.1-test does.
- Sahu Cloud live test (29 Oct 2026): MODEL got OpenRouter 429 "temporarily rate-limited upstream" (provider
  congestion); the fallback `nvidia/nemotron-3.5-lightning:free` returned HTTP 200 but no `content` text. Unconfirmed
  guess: it spent max_tokens on reasoning. Needs one or two more test requests before testers rely on the cloud brain.
- With Sahu Cloud built in, HYBRID/COMMAND_ONLY phones default to Auto with Sahu Cloud; FULL_LOCAL phones default to
  On device. Onboarding, the privacy policy and the data-safety draft describe this; the provider retention/training
  review and the contact email are still open. The 45/day global limit suits a small test group only.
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

## Step 12 release preparation

Continued from d3df646 on a new local release/step-12 branch, preserving history and main. The starting worktree was
clean; no applicable AGENTS.md was found. No push/main merge, Play upload, policy publication or signing-key creation.

- Release R8/resource shrinking enabled with targeted rules based on actual sherpa/LiteRT JNI, Room and serialization.
  Native libraries/assets remain included; ONNX/model files use noCompress.
- Release ai.sahu.heysahu, versionName 1.0.0, code 1; debug .dev suffix preserved. Reachable Git history only has code 1;
  confirm Play Console upload history before release.
- Release app logs suppressed; actual debug menu/command UI and diagnostic FileProvider/XML are debug-only.
  Compiled release checks confirm inspected debug/adb/log markers absent. Native diagnostics need phone review.
- docs/play contains privacy HTML, Data safety draft, permission reasons/exact UI explanations, store listing
  (71-character short description), checklist, dependency review, validation and secret review. Privacy wording explains
  text/history transmission, opt-in saved facts and the limits of that toggle. Contact remains a placeholder.
- Verified/reused 512x512 icon and generated 1024x500 feature graphic in docs/play/graphics. Four actual UI screenshots
  are BLOCKED: headless capture timed out, produced partial renders or stalled. Rejected images are not final assets.
  No installed emulator or attached device was available. Attempt fixture is outside the production suite.
- Final command: `.\gradlew.bat assembleDebug testDebugUnitTest minifyReleaseWithR8 mergeReleaseAssets mergeReleaseNativeLibs --console=plain`.
  JDK/cache paths are recorded above. BUILD SUCCESSFUL in 1m 9s; 93 tests / 19 suites, zero failures/errors/skips.
- checkReleaseSigning failed as expected: keystore.properties absent. bundleRelease/assembleRelease were not run.
  No release APK/AAB, packaged install/launch check or bundletool download estimate exists.
- Debug APK: app/build/outputs/apk/debug/app-debug.apk, 173,040,017 bytes (~165.0 MiB). Release minified DEX intermediate:
  3,895,104 bytes. All 15 staged assets match source hashes; required JNI libraries are present. Staged ELF LOAD
  alignment is 16KB, which is not final APK ZIP/device validation.
- Secret review covered current/pending files, all reachable Git blobs, debug APK and release DEX/resources/staged
  assets/native content. No real credential or credential-shaped candidate found. Bare matches are legitimate auth
  syntax, voice IDs, scanner patterns and binary/code fragments. Final signed packages must be rescanned.

Developer inputs still needed: authorized signing configuration; hosted model URLs/hashes or cloud-setup-only launch
decision; monitored contact and provider/privacy review; policy hosting; working screenshot/device environment;
Play account/version-code/testing confirmations. Required phone and signed-artifact checks remain open.
See [release validation](play/release-validation.md) for exact commands/results and [checklist](play/release-checklist.md).
Step 12 preparation does not establish release readiness.

## V2 onboarding bugfix audit

Fixed permission refresh, unavailable offline-model messaging, explicit wake-test consent/readiness, setup draft persistence/validation, responsive navigation and the blank You tab on branch `fix/v2-onboarding`, merged into `main`.
The bottom-navigation sizing bug was reproduced by a failed visibility assertion before the fix. Existing design and features were retained.
Final debug build and all 133 tests (24 suites, including 40 new regressions) passed. After merging into `main` (`876d107`), assembleDebug plus a forced rerun of testDebugUnitTest passed with 169 tests in 29 suites, 0 failures/errors/skips; a full-history secret scan found no credential-shaped matches. Physical microphone/wake/OEM acceptance is still pending because no Android device was attached.
See [onboarding audit](ONBOARDING-AUDIT.md) for coverage, artifact size and renderer/device limitations. `main` was pushed to origin; no production release was performed.
