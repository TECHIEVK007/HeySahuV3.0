# HeySahu — progress

**Status:** Stopped after Step 10 on 29 Oct 2026. Team test build 0.9.0-test.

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

- Nothing has been tested on a real phone yet. 0.9.0-test is the first device test.
- The crisis helpline fallback for countries other than India must change before release (India-only launch planned).
  Today, any country that isn't listed falls back to Tele-MANAS 14416.
- Model download URLs need your own hosting; there's no in-app model download yet.
- The release keystore hasn't been created yet.
- The Play closed test (12 testers, 14 days) hasn't started.
- Partial Step 11 work is parked on the local branch `wip/step-11` (builds and its tests pass, but it isn't reviewed or
  pushed). Reuse it or drop it when Step 11 starts.

## Step 11 prompt



## Step 12 prompt


