package ai.sahu.heysahu.wake

/** [keyword] is the tag from keywords.txt, e.g. HEY_SAHU. sherpa-onnx exposes no confidence score, only the threshold that fired. */
data class WakeDetection(val keyword: String, val tokens: List<String>, val threshold: Float, val timeMillis: Long)

/** Consumes 16 kHz mono float samples; the caller owns the microphone. Not thread-safe. */
interface WakeEngine {
    /** Returns a detection if a wake word ended in these samples. */
    fun accept(samples: FloatArray): WakeDetection?
    /** Drop buffered audio, e.g. after pausing to run ASR. */
    fun reset()
    fun release()
}
