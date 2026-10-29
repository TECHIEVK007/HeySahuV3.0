package ai.sahu.heysahu.core

import ai.sahu.heysahu.brain.BrainHelp
import ai.sahu.heysahu.safety.Helpline
import ai.sahu.heysahu.tools.ConfirmCard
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

/** A runtime permission a tool needs; the UI explains [why] and asks. */
data class PermissionAsk(val permission: String, val why: String)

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
    /** Wake-word listening is switched on (the service may also run briefly for a single tap-to-talk turn). */
    val wakeRunning = MutableStateFlow(false)
    /** Recorder and keyword engine are ready, rather than merely requested. */
    val wakeReady = MutableStateFlow(false)
    val lastWake = MutableStateFlow<WakeDetection?>(null)
    /** Short transient message for the status pill, e.g. "Didn't catch that". Cleared by the ViewModel. */
    val notice = MutableStateFlow<String?>(null)
    /** Increments on every word TTS starts speaking; drives the robot's mouth. */
    val wordPulse = MutableStateFlow(0L)
    /** Instructions the user must act on (e.g. push the model file); shown as a dialog until dismissed. */
    val brainHelp = MutableStateFlow<BrainHelp?>(null)
    val chatSetupRequired = MutableStateFlow(false)
    /** Level 0..1 of the voice audio being played, when the engine can measure it (sherpa); null otherwise. */
    val speakLevel = MutableStateFlow<Float?>(null)
    /** Voice engine used for the last reply, for the debug menu. */
    val ttsName = MutableStateFlow("—")
    /** Speech-to-text engine used for the last turn, for the debug menu. */
    val sttName = MutableStateFlow("—")
    /** Where the current/last reply comes from ("on device", "Sahu Cloud", "OpenRouter"); shown in the status pill. */
    val replySource = MutableStateFlow("on device")
    /** Sahu's own bounded mood (visual only); reset to NEUTRAL after Moods.MOOD_TTL_MS by the ViewModel. */
    val mood = MutableStateFlow(Mood.NEUTRAL)
    fun setMood(m: Mood) { mood.value = m }
    /** Crisis support card (helpline with tap-to-dial) until the user closes it. */
    val crisisHelpline = MutableStateFlow<Helpline?>(null)
    /** Onboarding's wake word demo: detections are reported but don't start a conversation. */
    val wakeDemo = MutableStateFlow(false)
    /** HIGH-risk action waiting for yes / no. */
    val confirmCard = MutableStateFlow<ConfirmCard?>(null)
    val permissionAsk = MutableStateFlow<PermissionAsk?>(null)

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
    val notice: StateFlow<String?> = SahuBus.notice.asStateFlow()
    val wordPulse: StateFlow<Long> = SahuBus.wordPulse.asStateFlow()
    val brainHelp: StateFlow<BrainHelp?> = SahuBus.brainHelp.asStateFlow()
    val speakLevel: StateFlow<Float?> = SahuBus.speakLevel.asStateFlow()
    val ttsName: StateFlow<String> = SahuBus.ttsName.asStateFlow()
    val confirmCard: StateFlow<ConfirmCard?> = SahuBus.confirmCard.asStateFlow()
    val replySource: StateFlow<String> = SahuBus.replySource.asStateFlow()
    val mood: StateFlow<Mood> = SahuBus.mood.asStateFlow()
    val crisisHelpline: StateFlow<Helpline?> = SahuBus.crisisHelpline.asStateFlow()

    fun dismissCrisisCard() {
        SahuBus.crisisHelpline.value = null
    }
    val permissionAsk: StateFlow<PermissionAsk?> = SahuBus.permissionAsk.asStateFlow()

    fun dismissPermissionAsk(granted: Boolean) {
        SahuBus.permissionAsk.value = null
        if (granted) SahuBus.notice.value = "Allowed \u00b7 say it again"
    }

    fun dismissBrainHelp() {
        SahuBus.brainHelp.value = null
    }

    init {
        viewModelScope.launch {
            // Moods are bounded: they fade back to neutral.
            SahuBus.mood.collectLatest {
                if (it != Mood.NEUTRAL) {
                    delay(Moods.MOOD_TTL_MS)
                    SahuBus.mood.compareAndSet(it, Mood.NEUTRAL)
                }
            }
        }
        viewModelScope.launch {
            SahuBus.notice.collectLatest {
                if (it != null) {
                    delay(VoiceConfig.NOTICE_SHOW_MS)
                    SahuBus.notice.compareAndSet(it, null)
                }
            }
        }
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
