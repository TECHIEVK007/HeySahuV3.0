# Step 12 release validation - 29 October 2026

**Release readiness blocked.** Base d3df646 on wip/step-11; work branch release/step-12. Main is unchanged.

## Commands and results

Installed JDK: C:\Users\saiva\.heysahu-toolchain\jdk\jdk-17.0.20.1+1.
Android SDK: C:\Users\saiva\AppData\Local\Android\Sdk.

```powershell
$env:JAVA_HOME='C:\Users\saiva\.heysahu-toolchain\jdk\jdk-17.0.20.1+1'
$env:GRADLE_USER_HOME='C:\Users\saiva\.gradle'
.\gradlew.bat assembleDebug testDebugUnitTest minifyReleaseWithR8 mergeReleaseAssets mergeReleaseNativeLibs --console=plain
```

Final: **BUILD SUCCESSFUL in 1m 9s**, 83 tasks: 27 executed, 56 up-to-date.
Complete production debug JVM/Robolectric suite: **93 tests / 19 suites; 0 failures, 0 errors, 0 skipped**.
R8 completed with code/resource shrinking enabled and no blanket warning suppression. Gradle reports deprecated features before Gradle 10.
Log: dist/step12/final-build.log (ignored local build artifact).

```powershell
.\gradlew.bat checkReleaseSigning --console=plain
```

Expected failure at checkReleaseSigning: **keystore.properties is absent** (exit 1, 52s).
No signing contents were read or printed. The guard also checks missing property names and missing keystore files without printing values.
bundleRelease and assembleRelease were **not run** at this blocker. No unsigned or debug-signed release was substituted.
No key was created. Cryptographic signing validation remains pending.

```powershell
$env:ANDROID_USER_HOME='C:\Users\saiva\.android'
& 'C:\Users\saiva\AppData\Local\Android\Sdk\platform-tools\adb.exe' devices -l
```

No devices were listed. SDK emulator/emulator.exe is absent. **No packaged release APK installation or launch smoke test ran.**
Robolectric and intermediate checks are not packaged startup or JNI-runtime proof.

```powershell
python tools/release/verify_release.py
python tools/release/secret_scan.py --history --include-untracked --artifact app/build/outputs/apk/debug/app-debug.apk --artifact app/build/intermediates/shrunk_resources_proto_format/release/minifyReleaseWithR8/shrunk-resources-proto-format-release.ap_ --directory app/build/intermediates/dex/release/minifyReleaseWithR8 --directory app/build/intermediates/assets/release --directory app/build/intermediates/merged_native_libs/release
```

Both checks passed. Release manifest: application ID ai.sahu.heysahu, version 1.0.0 / code 1, non-debuggable,
no diagnostic FileProvider. The minified DEX lacks inspected debug menu/command/log markers. All 15 staged assets
match source SHA-256 values; required sherpa/LiteRT JNI libraries are present. All 11 staged shared libraries have
16,384-byte ELF LOAD alignment, including dependency x86 files outside the app's selected ABI filters.
This does **not** validate final APK ZIP alignment or runtime on a 16KB-page device.
aapt2 confirms debug ID ai.sahu.heysahu.dev and ABIs arm64-v8a, armeabi-v7a, x86_64; all seven packaged ONNX assets are uncompressed.

## Artifacts

| Artifact | Size | Meaning |
|---|---:|---|
| app/build/outputs/apk/debug/app-debug.apk | 173,040,017 bytes (~165.0 MiB) | Debug only; 1.0.0 / code 1 / .dev suffix |
| app/build/intermediates/dex/release/minifyReleaseWithR8/classes.dex | 3,895,104 bytes | Minified intermediate, not an APK |
| app/build/outputs/mapping/release/mapping.prt | 5,551,155 bytes | AGP/R8 mapping output for this build |
| docs/play/graphics/app-icon-512.png | 94,364 bytes | 512x512 RGB; byte-identical copy of existing icon |
| docs/play/graphics/feature-graphic-1024x500.png | 452,276 bytes | Promotional graphic; exactly 1024x500 RGB |

There is **no release APK/AAB**. No bundletool size/per-ABI download estimate was run or invented.
When an AAB exists, record bundletool version and device SDK/ABI/density/language specs and assumptions.
Reachable Git history has versionCode 1 only; Play Console upload history is unavailable and must be checked.

## Screenshot capture - blocked

Four actual-UI scenes were attempted using production SahuTheme/CoreContent and synthetic sample data:
home idle, listening, confirmation and memory. API 35 native Robolectric configuration: w412dp-h892dp-420dpi.
PixelCopy failed four captures with frame timeouts. Native Canvas produced partial navigation-only images for three
scenes and timed out waiting for memory. The current-clock API attempt stalled and was interrupted.
No output is accepted or presented as a store screenshot. No emulator/device was available as fallback.

Rejected renders are only in ignored dist/step12/rejected-captures. The attempt is preserved as
 tools/release/PlayScreenshotsTest.kt.attempt, outside the production test suite; its test-only dependencies were removed.
The 93-test result above does not include or imply screenshot success. Supply a working renderer or emulator/device
and capture all four scenes before submission. The generated feature graphic is not a screenshot.

## Remaining release requirements

See release-checklist.md: existing authorized signing configuration, model hosting/hashes or explicit cloud-setup-only
launch scope, monitored privacy contact, provider retention/sharing/deletion review, privacy hosting, four UI captures,
signed minified APK installation/launch and physical-phone acceptance tests. Check JNI, Room, voice fallback, TalkBack,
large fonts, permission denial, microphone lifecycle, deletion and active-work races. Audit third-party native diagnostics.
Final signed APK/AAB secret and packaging checks remain pending. Nothing was pushed, uploaded or published.
