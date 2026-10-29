# Local release verification tools

Run from the repository root. Python 3 standard library is sufficient for the two scripts:

```powershell
python tools/release/verify_release.py
python tools/release/secret_scan.py --history --include-untracked --artifact app/build/outputs/apk/debug/app-debug.apk --directory app/build/intermediates/dex/release/minifyReleaseWithR8 --directory app/build/intermediates/assets/release --directory app/build/intermediates/merged_native_libs/release
```

verify_release.py expects the release R8/asset/native merge intermediates to exist. It checks release identity,
non-debuggability, removal of diagnostic provider/strings, model asset hashes, required JNI libraries and ELF load
segment alignments. It never packages/signs/installs an APK. APK ZIP alignment and actual JNI runtime behavior need
separate validation of a real signed artifact.

secret_scan.py scans tracked files (plus untracked nonignored worktree files when requested), every reachable Git
blob with --history, decompressed ZIP/APK entries and optional intermediate directories. It counts literal sk-,
Bearer, hf_ and AIza prefixes and tests credential-like shapes. It outputs locations/fingerprints, never values.
Exit code 2 means an unclassified candidate needs private review. It does not contact any service to test credentials.
The current-worktree counter is named tracked_files even when --include-untracked adds pending files.

PlayScreenshotsTest.kt.attempt is a diagnostic record of a failed capture experiment, not an active test or accepted
store asset. It needs Compose ui-test-junit4/ui-test-manifest dependencies and a working native renderer. The local
headless setup timed out/stalled or produced partial renders, so no success is claimed. Use an emulator/device or
repair the renderer before taking the four requested screenshots. Synthetic state has no personal data or real endpoints.
