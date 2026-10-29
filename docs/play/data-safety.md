# Play Data safety draft - review required

Scope: version 1.0.0 code in release/step-12. This is a developer worksheet, not a completed compliance declaration.
Review the actual configured services before answering Play Console. No artifact has been uploaded.

## Proposed answers and evidence

| Question / type | Draft answer | Evidence and unresolved detail |
|---|---|---|
| Does the app collect data off device? | Yes when cloud chat is configured and selected | OpenAiCompatibleBrain sends user text, recent in-memory turns and a system prompt. Optional relevant facts are added by BrainRouter. Do not answer "no collection" just because raw audio stays local. |
| Messages / other user-generated content | Optional collection for app functionality | Transcripts, chat history and replies reach a configured provider. Explicit memory facts are opt-in; history is sent regardless of the memory-sharing toggle. |
| Personal information / name / other information | May be included in free text or optional facts | Name, preferences and any user-entered personal details may occur. Review which Play categories apply to supported uses. Do not claim automatic redaction. |
| Health and fitness / health information | Potentially present; developer decision required | Crisis-related or health conversations and history can reach a cloud provider. Resolve sensitive-data declarations and health-app policy applicability before launch. |
| Contacts and calendar | Local permission-gated reads; no bulk upload implemented | Device tools read on device. Contact/event details supplied in user text can nevertheless be included in chat. Follow the Console's current calendar/other-personal-information taxonomy. |
| Audio / voice recordings | No microphone audio uploaded by HeySahu's cloud-brain implementation | ASR/KWS/VAD are local and no audio-file recorder is implemented. System TTS receives reply text and may use a network service; audit the engine assumption. |
| Device or other identifiers / diagnostics | No app analytics/advertising identifier SDK observed; review provider metadata | Providers see IP/network metadata. Debug-only explicit diagnostic sharing includes manufacturer/model, OS, RAM/ABI/tier, version and logs. Release native runtime behavior needs device validation. |
| Financial information | No payment/account collection feature observed | Users could type sensitive information; no payment SDK or paid-model selection implemented. |
| Purpose | App functionality | No advertising/personalized-ad or analytics pipeline found in the inspected dependencies/source. |
| Required or optional | Cloud transmission optional overall | Cloud text/history is required for a cloud reply. On-device mode needs installed compatible files; release model downloads remain disabled. Phone actions can still work locally. |
| Third-party sharing | Unresolved classification: review each recipient | OpenRouter, its selected upstream provider, a user-configured Sahu Cloud endpoint and its upstreams may receive text. Do not assume every recipient qualifies as a service provider or user-initiated sharing exception. |
| Ephemeral processing | Unresolved; do not claim it | Need written retention/training/logging details from each provider/server operator. |
| Encrypted in transit | HTTPS enforced for remote provider configuration | Localhost/127.0.0.1/10.0.2.2 HTTP exceptions exist for development. Transport is not end-to-end encryption against the provider. Verify final release network policy. |
| Deletion request/mechanism | Local deletion available; external deletion unresolved | Settings Delete all data clears local app data/credentials and stops work, retaining model files. It cannot delete provider-held requests or external exports. Supply contact and provider deletion procedure. |
| Independent security review / families / certifications | Not established | Do not mark certifications or child-directed status without evidence. Developer must decide audience and complete any applicable policies. |

## Required provider review

For OpenRouter and every enabled model provider, document identity, terms, retention, model-training use, subprocessors,
processing regions, deletion/contact route and contractual status. Repeat for the actual Sahu Cloud server and any upstream.
No production endpoint, provider contract or hosting policy is assumed from placeholder configuration.

Code evidence: brain/BrainRouter.kt, brain/OpenAiCompatibleBrain.kt, brain/CloudSettings.kt,
memory/MemoryStore.kt, memory/MemoryExport.kt, voice/VoicePipeline.kt, voice/AndroidTts.kt,
core/TestLog.kt, AndroidManifest.xml and app/build.gradle.kts.

Current primary guidance: [Play Data safety definitions](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en).
Off-device transmission must be assessed even when processing is ephemeral; service-provider and user-initiated sharing exceptions need factual review.
