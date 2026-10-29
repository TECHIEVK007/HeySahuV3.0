# Release checklist - blocked, not ready to publish

## Completed preparation

- [x] Continue from Step 11 d3df646 on a separate local release/step-12 branch; preserve history/main.
- [x] Set versionName 1.0.0, versionCode 1, applicationId ai.sahu.heysahu; preserve debug .dev suffix.
- [x] Enable release code/resource shrinking and targeted JNI/Room rules; inspect actual AARs.
- [x] Guard release diagnostics, debug menu and adb help; debug-only diagnostic FileProvider.
- [x] Draft privacy policy, Data safety worksheet, permission justifications and store text.
- [x] Reuse verified 512x512 icon and produce a 1024x500 feature graphic.

See release-validation.md for actual build, test, screenshot and artifact outcomes; unchecked items below cannot be inferred from Robolectric.

## Signing and Play identity - developer input required

- [ ] Supply an existing, authorized release/upload keystore and complete gitignored keystore.properties:
  storeFile, storePassword, keyAlias, keyPassword. Current blocker: keystore.properties absent.
- [ ] Confirm Play signing/upload certificate ownership and previously used version codes in Play Console.
  Reachable repository history shows only code 1; no higher release code was found. Play Console history is unavailable.
- [ ] Run checkReleaseSigning, then bundleRelease and assembleRelease using that real configuration.
  Never generate a key or substitute debug signing as a workaround.
- [ ] Retain R8 mapping/native symbol records for this exact version. Review signing certificate and release flags.

## Models, dependencies and runtime

- [ ] Supply your model hosting HTTPS URLs and SHA-256 values in ModelCatalog, or explicitly approve a cloud-setup-only launch.
- [ ] Verify model formats, required archive layout, licenses/attributions and distribution rights, including eSpeak NG data and each voice/model.
- [ ] Exercise resume, hash rejection, Wi-Fi waiting, low storage, cancel/delete races and reset during active downloads with real hosting.
- [ ] Install and launch the actual signed minified release APK; verify all declared ABIs, JNI model initialization,
  Room persistence, system/native voice fallback and cold-start behavior. Robolectric is not proof of installation.
- [ ] Verify 16KB page-size compatibility, native alignment, supported SDK/ABI combinations and Play pre-launch reports.
- [ ] Run bundletool on the actual AAB for explicit device specs (SDK, ABI, density, language). No estimates before an AAB/tooling exists.

## Privacy, permissions and store assets

- [ ] Replace [CONTACT EMAIL - REQUIRED] with a monitored address and confirm developer identity.
- [ ] Publish the reviewed policy at https://sahuai.in/heysahu/privacy (not published by this task).
- [ ] Review OpenRouter/upstream and actual Sahu Cloud terms: retention, training, sharing, regions and deletion.
- [ ] Finalize Data safety, target audience/content rating, health-related policy applicability and foreground-service declarations/videos.
- [ ] Check TalkBack, 200% font, permissions/denials, wake-demo lifecycle, notification Stop, OEM battery settings,
  follow-up listening, confirmation cards, memory editing/deletion, JSON export and delete-all on physical phones.
- [ ] Confirm screenshot captures/provenance and store visual accuracy against the final release UI; native UI-render screenshots are not device installation evidence.
- [ ] Re-scan final APK/AAB contents (DEX, resources, assets, native libraries) and relevant Git history for secrets;
  any real secret requires revocation/rotation and history cleanup before publication.
- [ ] Review third-party native runtime diagnostics on a phone; application-level logging guards cannot prove native code never logs sensitive content.
- [ ] Confirm Play testing requirements for this developer account, testers and test duration in Console; prior project plan mentioned 12 testers / 14 days but actual account requirements must be checked.

No push, main merge, Play upload, policy publication or signing-key creation is authorized by this preparation.
