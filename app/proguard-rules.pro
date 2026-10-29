# JNI entry points are resolved by symbol names; keep descriptor class names too.
-keepclasseswithmembers,includedescriptorclasses class com.k2fsa.sherpa.onnx.* {
    native <methods>;
}
-keepclasseswithmembers,includedescriptorclasses class com.google.ai.edge.litertlm.LiteRtLmJni {
    native <methods>;
}

# sherpa's C++ reads nested configuration fields by name, not through Kotlin calls.
# Keep members of reachable configuration DTOs, not all recognizer/voice implementations.
-keepclassmembers,includedescriptorclasses class com.k2fsa.sherpa.onnx.*Config { <fields>; }
-keepclassmembers,includedescriptorclasses class com.k2fsa.sherpa.onnx.EndpointRule { <fields>; }
# Objects constructed by FindClass/NewObject in the ASR, KWS, VAD and TTS paths.
-keep class com.k2fsa.sherpa.onnx.OnlineRecognizerResult { *; }
-keep class com.k2fsa.sherpa.onnx.KeywordSpotterResult { *; }
-keep class com.k2fsa.sherpa.onnx.SpeechSegment { *; }
-keep class com.k2fsa.sherpa.onnx.GeneratedAudio { *; }

# LiteRT JNI getters, exception constructors and callback method names (AAR has no consumer rules).
-keep class com.google.ai.edge.litertlm.SamplerConfig { *; }
-keep class com.google.ai.edge.litertlm.ThinkingConfig { *; }
-keep class com.google.ai.edge.litertlm.RepetitionPenaltyConfig { *; }
-keep class com.google.ai.edge.litertlm.NoRepeatNgramConfig { *; }
-keep class com.google.ai.edge.litertlm.BenchmarkInfo { *; }
-keep class com.google.ai.edge.litertlm.LiteRtLmJniException { *; }
-keep class com.google.ai.edge.litertlm.InputData$* { *; }
-keep interface com.google.ai.edge.litertlm.LiteRtLmJni$JniMessageCallback { *; }
-keepclassmembers class * implements com.google.ai.edge.litertlm.LiteRtLmJni$JniMessageCallback { public <methods>; }
-keep interface com.google.ai.edge.litertlm.LiteRtLmJni$JniInferenceCallback { *; }
-keepclassmembers class * implements com.google.ai.edge.litertlm.LiteRtLmJni$JniInferenceCallback { public <methods>; }

# Room creates this generated database implementation by name. DAOs/entities are referenced directly.
-keep class ai.sahu.heysahu.memory.MemoryDb_Impl { <init>(); }

# App JSON uses explicit org.json fields; LiteRT uses Gson's JsonObject/JsonElement tree API.
# Gson and AndroidX supply consumer rules: no blanket app DTO/serialization package keep is needed.
# No global -dontwarn/-dontshrink/-dontobfuscate options.
