package ai.sahu.heysahu.voice

import kotlin.math.log10

object VoiceConfig {
    /** End of utterance after this much silence (Silero VAD min silence). */
    const val SILENCE_END_MS = 1_200
    /** Hard cap on one utterance. */
    const val MAX_UTTERANCE_MS = 10_000
    /** After a wake word, give up if no speech starts within this time. */
    const val NO_SPEECH_TIMEOUT_MS = 5_000
    /** Follow-up mode: after Sahu speaks, listen this long for more without the wake word. */
    const val FOLLOW_UP_LISTEN_MS = 5_000
    /** "Let's talk": the conversation ends after this much silence. */
    const val CONVERSATION_SILENCE_MS = 8_000
    /** How long a recoverable error stays on screen before going back to wake listening. */
    const val ERROR_SHOW_MS = 2_000L
    /** How long a status-pill notice ("Didn't catch that") stays up. */
    const val NOTICE_SHOW_MS = 2_500L

    const val VAD_THRESHOLD = 0.5f
    const val VAD_MIN_SPEECH_S = 0.25f
    const val VAD_WINDOW = 512 // Silero needs 512-sample windows at 16 kHz
    /** Silence appended before finalizing so the streaming model flushes the last word. */
    const val TAIL_PADDING_MS = 300
    const val ASR_THREADS = 2

    const val SAMPLE_RATE = 16_000
    const val CHUNK = VAD_WINDOW * 3 // 96 ms per mic read, a whole number of VAD windows

    // ---- Voice output ----
    /** Applied to every engine. Sherpa: generation speed; Android TTS: speech rate. */
    const val TTS_SPEED = 1.0f
    /** 1.0 = natural. Sherpa voices: AudioTrack pitch shift; Android TTS: setPitch. */
    const val TTS_PITCH = 1.0f
    const val TTS_THREADS = 2

    /** Folder (under getExternalFilesDir("models"), next to Gemma) for each sherpa voice model. */
    enum class TtsModel(val dir: String, val label: String) {
        KOKORO("kokoro-int8-multi-lang-v1_0", "Kokoro"),
        PIPER_AMY("vits-piper-en_US-amy-medium-int8", "Piper amy"),
    }

    /** Kokoro v1.0 voices; the index is the speaker ID (read from the model's metadata). a/b = US/UK English, f/m = female/male. */
    val KOKORO_VOICES = listOf(
        "af_alloy", "af_aoede", "af_bella", "af_heart", "af_jessica", "af_kore", "af_nicole", "af_nova", "af_river", "af_sarah",
        "af_sky", "am_adam", "am_echo", "am_eric", "am_fenrir", "am_liam", "am_michael", "am_onyx", "am_puck", "am_santa",
        "bf_alice", "bf_emma", "bf_isabella", "bf_lily", "bm_daniel", "bm_fable", "bm_george", "bm_lewis", "ef_dora", "em_alex",
        "ff_siwis", "hf_alpha", "hf_beta", "hm_omega", "hm_psi", "if_sara", "im_nicola", "jf_alpha", "jf_gongitsune", "jf_nezumi",
        "jf_tebukuro", "jm_kumo", "pf_dora", "pm_alex", "pm_santa", "zf_xiaobei", "zf_xiaoni", "zf_xiaoxiao", "zf_xiaoyi", "zm_yunjian",
        "zm_yunxi", "zm_yunxia", "zm_yunyang", "em_santa",
    )
    /** Warm US female, Kokoro's highest-rated English voice. Other warm options: af_bella, af_nicole, bf_emma. */
    const val KOKORO_VOICE = "af_heart"
    /** Piper amy has a single speaker. */
    const val PIPER_SPEAKER = 0

    const val ASR_DIR = "asr"
    const val VAD_MODEL = "vad/silero_vad.onnx"

    /** Mic RMS (0..1 full scale) → 0..1 level for the UI: -50 dBFS → 0, -10 dBFS → 1. */
    fun level(rms: Double): Float =
        if (rms <= 0.0) 0f else ((20 * log10(rms) + 50) / 40).toFloat().coerceIn(0f, 1f)
}
