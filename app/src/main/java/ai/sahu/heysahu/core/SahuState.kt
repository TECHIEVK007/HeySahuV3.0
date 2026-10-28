package ai.sahu.heysahu.core

import ai.sahu.heysahu.voice.VoiceConfig
import ai.sahu.heysahu.wake.WakeDetection
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

sealed interface SahuState {
    data object Idle : SahuState
    data object Listening : SahuState
    data object Thinking : SahuState
    data class Speaking(val text: String) : SahuState
    data class Error(val msg: String) : SahuState
}

/** Process-wide assistant state. WakeService's pipeline writes it (main thread, except amplitude); the UI reads it. */
object SahuBus {
    val state = MutableStateFlow<SahuState>(SahuState.Idle)
    /** Last utterance or reply, shown under the core. */
    val caption = MutableStateFlow("Say \"Hey Sahu\"")
    /** Mic level 0..1. */
    val amplitude = MutableStateFlow(0f)
    val wakeRunning = MutableStateFlow(false)
    val lastWake = MutableStateFlow<WakeDetection?>(null)

    fun set(s: SahuState) {
        state.value = s
        when (s) {
            is SahuState.Speaking -> caption.value = s.text
            is SahuState.Error -> caption.value = s.msg
            else -> Unit
        }
    }
}

class SahuViewModel : ViewModel() {
    val state: StateFlow<SahuState> = SahuBus.state.asStateFlow()
    val caption: StateFlow<String> = SahuBus.caption.asStateFlow()
    val amplitude: StateFlow<Float> = SahuBus.amplitude.asStateFlow()
    val wakeRunning: StateFlow<Boolean> = SahuBus.wakeRunning.asStateFlow()
    val lastWake: StateFlow<WakeDetection?> = SahuBus.lastWake.asStateFlow()

    init {
        // Fatal errors (e.g. mic busy) stop the service, so nobody else clears them.
        viewModelScope.launch {
            SahuBus.state.collectLatest {
                if (it is SahuState.Error) {
                    delay(VoiceConfig.ERROR_SHOW_MS)
                    SahuBus.state.compareAndSet(it, SahuState.Idle)
                }
            }
        }
    }

    fun debugCycle() = SahuBus.set(
        when (SahuBus.state.value) {
            SahuState.Idle -> SahuState.Listening
            SahuState.Listening -> SahuState.Thinking
            SahuState.Thinking -> SahuState.Speaking("Hi, I'm Sahu. Running fully on device.")
            is SahuState.Speaking -> SahuState.Error("Mic unavailable")
            is SahuState.Error -> SahuState.Idle
        }
    )
}
