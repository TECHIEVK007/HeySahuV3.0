# HeySahu V2 onboarding audit — 29 October 2026

Workspace: `C:\Chatgpt Projects\HeySahu`; branch `fix/v2-onboarding`, based on `83d4b81`.
Existing app design, six onboarding steps, cloud providers, debug model installation, memory editing/deletion and other features are retained.

## Findings and changes

| Area | Finding | Fix and automated coverage |
| --- | --- | --- |
| Step 1 — Meet Sahu | Navigation/progress needed regression coverage. | Existing introduction retained; six-step navigation test checks each screen, Back, Next, Finish and allowed Skip paths. |
| Step 2 — Name | Draft existed only in saved composition state; blank consented names had no validation. | Persist the draft in the app's existing preferences; validate optional/consented names, length, control characters and Unicode letters. Save a memory only with consent at completion. Back, composition restoration, cold-store reload and reset have tests. |
| Step 3 — Permissions | Badges cached dialog results; returning from Settings and notification/channel blocks were not reflected. | Read microphone runtime permission, notification runtime permission on API 33+, app notification enablement and the wake channel's block state. Refresh on resume and after permission results. Allow denial/continuation and offer app settings. System-shadow tests cover API 32 and 35; UI tests grant/revoke permissions across lifecycle events. |
| Step 4 — Brain | Hardware eligibility was presented as a usable offline feature despite missing hosting. | Distinguish unsupported hardware, installed model, configured download and unavailable download. This build explicitly disables the unconfigured download and explains optional cloud setup/phone actions. Tests cover all states and the disabled button. No fabricated URL/hash or gated download was added. |
| Step 5 — Wake demo | Entering the step automatically started recording; lifecycle handlers overlapped; Keep could retain unintended listening. | Explicit Start/Stop test, real recorder/keyword-engine readiness, bounded startup failure feedback, timestamped detection feedback and clamped live microphone levels. Permission alone never starts a test. Temporary recording stops on exit/background. Keep is a saved choice applied only on Finish/Skip; revoking it before completion prevents background listening. Completion hands an active microphone over without queuing stop/start. Controller and UI tests cover these transitions. |
| Step 6 — Battery | Required navigation/regression check. | Existing manufacturer-specific guidance and settings fallback retained; Finish and Skip exercised. Existing OEM mapping tests remain passing. Actual OEM settings launch still needs a device. |
| Responsive navigation | Equal controls could become cramped with large fonts. | Scrollable content and IME padding; equal-width controls normally, stacked at narrow widths/large font scale. UI geometry tests cover 360dp portrait, 320x480 at 200% font, and 800x360 landscape. |
| You tab | Bottom navigation's fillMaxSize consumed the parent's height, leaving the page invisible. Loading rendered no status and database/search errors had no visible state. | Navigation now wraps its content with a minimum touch target. You displays loading, empty, saved/search results, or a retryable error. Tests assert actual visibility through CoreContent, real Room facts/search, and failure/cancellation state handling. Existing memory mutation features remain. |

## Final automated verification

```powershell
$env:JAVA_HOME='C:\Users\saiva\.heysahu-toolchain\jdk\jdk-17.0.20.1+1'
$env:GRADLE_USER_HOME='C:\Users\saiva\.gradle'
.\gradlew.bat assembleDebug testDebugUnitTest --offline --console=plain
```

Successful debug compilation/package and complete test suite: **133 tests across 24 suites; zero failures, errors or skips**.
Includes **40 new regressions**, with 19 Compose UI tests plus permission, persistence, wake-consent and memory-state tests.
Gradle's existing pre-Gradle-10 deprecation warning remains.

Debug APK: `app/build/outputs/apk/debug/app-debug.apk` — **173,057,508 bytes**.
The debug package is `ai.sahu.heysahu.dev`; this is not a signed production release.

## Practical limits / device acceptance

`adb devices -l` listed no connected devices. Automated wake feedback tests inject timestamped detections/readiness/levels into the same state consumed by the UI; they do not prove acoustic recognition or microphone hardware. Permission tests use Android system shadows rather than a phone.

Still verify on a real phone: live Hey Sahu/Sahana detection, actual microphone levels, Android sensor-privacy/microphone contention, notification Stop, background/foreground behavior, OEM battery screens, keyboard/layout at the user's display settings and TalkBack.

The unchanged memory edit dialog hit a headless Compose/Robolectric idling limitation during exploratory tests. Final memory UI tests cover visible empty/saved/search states and the edit entry action; existing Room tests cover edit/delete operations. End-to-end dialog editing still needs a device test.

Signing configuration, model hosting and store-readiness blockers from Step 12 remain separate. No release key was created, and no code was pushed or published by this audit.
