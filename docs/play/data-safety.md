# Play Data safety draft - review required

Scope: version 1.0.0 code in release/step-12. This is a developer worksheet, not a completed compliance declaration.
Review the actual configured services before answering Play Console. No artifact has been uploaded.

## Proposed answers and evidence

| Question / type | Draft answer | Evidence and unresolved detail |
|---|---|---|
| Does the app collect data off device? | Yes when the cloud brain is used | OpenAiCompatibleBrain sends user text, recent in-memory turns and a system prompt. Relevant memory facts are added only when "Share memories with cloud" is on (off by default). Do not answer "no collection" just because raw audio stays local. Builds with the built-in Sahu Cloud use it by default on HYBRID/COMMAND_ONLY phones (Auto mode); FULL_LOCAL phones default to On device and use the cloud only after the user switches to Auto/Cloud only. |
| Messages / other user-generated content | Optional collection for app functionality | Transcripts, chat history and replies reach a configured provider. Explicit memory facts are opt-in; history is sent regardless of the memory-sharing toggle. |
| Personal information / name / other information | May be included in free text or optional facts | Name, preferences and any user-entered personal details may occur. Review which Play categories apply to supported uses. Do not claim automatic redaction. |
| Health and fitness / health information | Potentially present; developer decision required | Crisis-related or health conversations and history can reach a cloud provider. Resolve sensitive-data declarations and health-app policy applicability before launch. |
| Contacts and calendar | Local permission-gated reads; no bulk upload implemented | Device tools read on device. Contact/event details supplied in user text can nevertheless be included in chat. Follow the Console's current calendar/other-personal-information taxonomy. |
| Audio / voice recordings | No by default; yes (to Google) only when "Use Google online speech recognition" is on (off by default) | KWS is local sherpa-onnx. ASR is Android's on-device recognizer (createOnDeviceSpeechRecognizer, en-IN) when available, else local sherpa-onnx. If the user opts in under Settings > Speech and no on-device recognizer exists, AndroidSttEngine uses SpeechRecognizer.createSpeechRecognizer, and Google's service receives the spoken-request audio (not wake listening). HeySahu never receives or stores that audio. No audio-file recorder is implemented. System TTS receives reply text and may use a network service; audit the engine assumption. |
| Device or other identifiers / diagnostics | Random per-install ID sent to the built-in Sahu Cloud (rate limiting only); no advertising identifier | The ID is a random UUID created on first use (CloudSettings.installId), reset by Delete all data or reinstalling, and never sent to a user-configured server. The Worker logs only a truncated SHA-256 hash of it with model, status and latency, never message text. Decide whether Play's "Device or other IDs" category applies. Providers see IP/network metadata. Debug-only explicit diagnostic sharing includes manufacturer/model, OS, RAM/ABI/tier, version and logs. Release native runtime behavior needs device validation. |
| Financial information | No payment/account collection feature observed | Users could type sensitive information; no payment SDK or paid-model selection implemented. |
| Purpose | App functionality | No advertising/personalized-ad or analytics pipeline found in the inspected dependencies/source. |
| Required or optional | Cloud transmission optional overall | Cloud text/history is required for a cloud reply. On-device mode needs installed compatible files; release model downloads remain disabled. Phone actions can still work locally. |
| Premium cloud voice | Yes when "Premium cloud voice (ElevenLabs)" is on (off by default) and the phone is online | CloudTts sends each reply sentence's text (max 400 chars) with the app token and random install ID to Sahu Cloud /v1/tts, which forwards the text only to ElevenLabs and streams back audio. No microphone audio or user transcript. The Worker counts characters per install ID (1,000/day) and globally (18,000/month) and logs device hash, character count, status and latency, never the text. Off, offline, over the limit or a 5 s timeout: the on-phone voice speaks. |
| Third-party sharing | Unresolved classification: review each recipient | Built-in path: Sahu Cloud (developer-operated Cloudflare Worker, server/sahu-cloud-worker) → OpenRouter → the free model's provider. Premium voice: Sahu Cloud → ElevenLabs (assistant reply text). User-configured paths: OpenRouter and its provider, or the user's own Sahu Cloud endpoint and its upstreams. Do not assume every recipient qualifies as a service provider or user-initiated sharing exception. |
| Ephemeral processing | Unresolved; do not claim it | Sahu Cloud itself stores no message text (logs: device hash, model, status, latency; Cloudflare's own platform logging still applies). OpenRouter and model-provider retention and training use are not guaranteed by us; need written details from each. |
| Encrypted in transit | HTTPS enforced for remote provider configuration | Localhost/127.0.0.1/10.0.2.2 HTTP exceptions exist for development. Transport is not end-to-end encryption against the provider. Verify final release network policy. |
| Deletion request/mechanism | Local deletion available; external deletion unresolved | Settings Delete all data clears local app data/credentials and stops work, retaining model files. It cannot delete provider-held requests or external exports. Supply contact and provider deletion procedure. |
| Independent security review / families / certifications | Not established | Do not mark certifications or child-directed status without evidence. Developer must decide audience and complete any applicable policies. |

## Required provider review

For OpenRouter and every enabled model provider, document identity, terms, retention, model-training use, subprocessors,
processing regions, deletion/contact route and contractual status. Repeat for the built-in Sahu Cloud (Cloudflare account, Worker logs/observability retention) and its upstreams:
currently OpenRouter with `google/gemma-4-31b-it:free` and fallback `nvidia/nemotron-3.5-lightning:free` (wrangler.toml),
and ElevenLabs (`eleven_flash_v2_5`) for the premium voice: review its retention, training use and zero-retention options for the plan used.
No production endpoint, provider contract or hosting policy is assumed from placeholder configuration.

Code evidence: brain/BrainRouter.kt, brain/OpenAiCompatibleBrain.kt, brain/CloudSettings.kt,
memory/MemoryStore.kt, memory/MemoryExport.kt, voice/VoicePipeline.kt, voice/AndroidSttEngine.kt, voice/AndroidTts.kt, voice/CloudTts.kt,
core/TestLog.kt, AndroidManifest.xml and app/build.gradle.kts.

Current primary guidance: [Play Data safety definitions](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en).
Off-device transmission must be assessed even when processing is ephemeral; service-provider and user-initiated sharing exceptions need factual review.
