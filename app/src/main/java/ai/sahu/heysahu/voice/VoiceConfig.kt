package ai.sahu.heysahu.voice

import kotlin.math.log10

object VoiceConfig {
    /** End of utterance after this much silence (Silero VAD min silence). */
    const val SILENCE_END_MS = 1_200
    /** Hard cap on one utterance. */
    const val MAX_UTTERANCE_MS = 10_000
    /** After a wake word, give up if no speech starts within this time. */
    const val NO_SPEECH_TIMEOUT_MS = 5_000
    const val THINKING_MS = 300L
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

    const val ASR_DIR = "asr"
    const val VAD_MODEL = "vad/silero_vad.onnx"

    /** Mic RMS (0..1 full scale) → 0..1 level for the UI: -50 dBFS → 0, -10 dBFS → 1. */
    fun level(rms: Double): Float =
        if (rms <= 0.0) 0f else ((20 * log10(rms) + 50) / 40).toFloat().coerceIn(0f, 1f)
}
