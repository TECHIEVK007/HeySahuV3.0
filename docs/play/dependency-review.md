# Dependency shrinking review

Inspected the actual installed artifacts, not only their names:

- app/libs/sherpa-onnx-static-link-onnxruntime-2.0.1.aar: its proguard.txt is empty. ARM64 native strings
  contain JNI class descriptors for nested configuration DTOs and FindClass names for ASR/KWS/VAD/TTS results.
  javap confirms native methods on OnlineRecognizer, OnlineStream, KeywordSpotter, Vad and OfflineTts.
  Targeted rules retain native method names/descriptors, reachable configuration fields (including EndpointRule),
  and native-created OnlineRecognizerResult, KeywordSpotterResult, SpeechSegment and GeneratedAudio objects.
  This does not keep the entire sherpa package or all optional recognizer implementations.
- com.google.ai.edge.litertlm:litertlm-android:0.18.1 AAR: no consumer ProGuard file. Inspected native class
  strings and javap for LiteRtLmJni and Conversation$JniMessageCallbackImpl. Rules retain native declarations,
  the inspected config/getter DTOs, InputData variants, BenchmarkInfo, JNI exception and callback signatures.
  Session callbacks are also retained for the linked JNI API; no blanket LiteRT package keep is used.
- Room 2.8.5 / KSP: generated DAOs/entities are statically referenced. AndroidX consumer rules are retained,
  with an explicit MemoryDb_Impl no-argument constructor rule for generated-name instantiation.
- Serialization: app requests/exports use explicit org.json keys. LiteRT's inspected code uses Gson's
  JsonObject/JsonElement tree conversions. Gson ships consumer rules. App ToolSpec/OpenApiSpec builds its
  own OpenAPI JSON and does not use the library's reflection-based annotated-tool overload.
  No blanket Gson or app-entity keep rule was added.
- Compose, WorkManager and AndroidX bring their consumer rules. Release code/resource shrinking remains enabled.
  No global dontwarn/dontshrink/dontobfuscate workaround was introduced.

Model .onnx/.bin/.litertlm files are configured noCompress. Source assets are hash-compared with staged release assets.
No ABI or native-library exclusion was added. Declared ABIs remain arm64-v8a, armeabi-v7a, x86_64;
LiteRT-LM supplies ARM64/x86_64 only, so 32-bit devices rely on the existing tier/router behavior.

Release app logs go through SahuLog, guarded by BuildConfig.DEBUG. Actual debug menu and command/clipboard UI
implementations live in src/debug, with no-op declarations in src/release. The diagnostic FileProvider/path XML
are debug-only. Native library logging behavior is outside that wrapper and still requires real-phone review.

R8 success proves static optimization completed. It does not prove JNI callbacks, reflection or native model loading
work on a real phone. Verify the exact signed minified APK, including cold startup, Room, KWS/ASR and each model backend.
Keep the generated mapping output for the exact distributed artifact.

Primary reference: [Android keep rules and dynamic/JNI entry points](https://developer.android.com/topic/performance/app-optimization/keep-rules-overview).
