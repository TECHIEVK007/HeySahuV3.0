package ai.sahu.heysahu.wake

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** [keyword] is the tag from keywords.txt, e.g. HEY_SAHU. sherpa-onnx exposes no confidence score, only the threshold that fired. */
data class WakeDetection(val keyword: String, val tokens: List<String>, val threshold: Float, val timeMillis: Long)

interface WakeEngine {
    /** Starts listening on a background thread; callbacks arrive on that thread. */
    fun start(onWake: (WakeDetection) -> Unit, onError: (String) -> Unit)
    fun stop()
}

/** Process-wide link between WakeService and the UI. */
object WakeEvents {
    val running = MutableStateFlow(false)
    val detections = MutableSharedFlow<WakeDetection>(extraBufferCapacity = 4)
    val errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
}
