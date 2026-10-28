package ai.sahu.heysahu.core

import ai.sahu.heysahu.wake.WakeConfig
import ai.sahu.heysahu.wake.WakeDetection
import ai.sahu.heysahu.wake.WakeEvents
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

sealed interface SahuState {
    data object Idle : SahuState
    data object Listening : SahuState
    data object Thinking : SahuState
    data class Speaking(val text: String) : SahuState
    data class Error(val msg: String) : SahuState
}

class SahuViewModel : ViewModel() {
    private val _state = MutableStateFlow<SahuState>(SahuState.Idle)
    val state: StateFlow<SahuState> = _state.asStateFlow()

    private val _caption = MutableStateFlow("Say \"Hey Sahu\"")
    /** Last utterance or reply, shown under the core. */
    val caption: StateFlow<String> = _caption.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    /** Mic level 0..1. */
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    val wakeRunning: StateFlow<Boolean> = WakeEvents.running.asStateFlow()

    private val _lastWake = MutableStateFlow<WakeDetection?>(null)
    val lastWake: StateFlow<WakeDetection?> = _lastWake.asStateFlow()

    private var listeningTimeout: Job? = null

    init {
        // shortcut: fake mic level while Listening; replace with real level from voice/ when it exists.
        viewModelScope.launch {
            while (true) {
                _amplitude.value = if (_state.value == SahuState.Listening) Random.nextFloat() else 0f
                delay(90)
            }
        }
        viewModelScope.launch {
            WakeEvents.detections.collect { d ->
                _lastWake.value = d
                _caption.value = d.keyword.split('_').joinToString(" ") { it.lowercase().replaceFirstChar(Char::titlecase) }
                setState(SahuState.Listening)
                // No speech recognition yet: fall back to Idle if nothing follows.
                listeningTimeout?.cancel()
                listeningTimeout = launch {
                    delay(WakeConfig.LISTENING_TIMEOUT_MS)
                    if (_state.value == SahuState.Listening) setState(SahuState.Idle)
                }
            }
        }
        viewModelScope.launch { WakeEvents.errors.collect { setState(SahuState.Error(it)) } }
    }

    fun setState(s: SahuState) {
        _state.value = s
        when (s) {
            is SahuState.Speaking -> _caption.value = s.text
            is SahuState.Error -> _caption.value = s.msg
            else -> Unit
        }
    }

    fun debugCycle() = setState(
        when (_state.value) {
            SahuState.Idle -> SahuState.Listening
            SahuState.Listening -> SahuState.Thinking
            SahuState.Thinking -> SahuState.Speaking("Hi, I'm Sahu. Running fully on device.")
            is SahuState.Speaking -> SahuState.Error("Mic unavailable")
            is SahuState.Error -> SahuState.Idle
        }
    )
}
