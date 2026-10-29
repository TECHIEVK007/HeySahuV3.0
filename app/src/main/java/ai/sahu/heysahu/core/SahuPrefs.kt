package ai.sahu.heysahu.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VoiceEngine { AUTO, KOKORO, PIPER, SYSTEM }

/** Speech-to-text. AUTO = Android on-device en-IN when available, else sherpa (and sherpa again if en-IN is missing). */
enum class SpeechEngine { AUTO, ANDROID, SHERPA }

data class UserPrefs(
    /** After Sahu speaks, listen a few seconds for a follow-up without the wake word. */
    val followUp: Boolean = true,
    val onboardingDone: Boolean = false,
    val voiceEngine: VoiceEngine = VoiceEngine.AUTO,
    /** Kokoro speaker name, one of VoiceConfig.KOKORO_VOICES. */
    val kokoroVoice: String = "af_heart",
    /** 0.7 – 1.4. */
    val speechSpeed: Float = 1.0f,
    /** 0 = only very clear "Hey Sahu", 1 = most eager. See [WakeSensitivity]. */
    val wakeSensitivity: Float = 0.5f,
    /** Model downloads on mobile data (default: Wi-Fi only). */
    val downloadOnMobileData: Boolean = false,
    /** Speak replies with ElevenLabs via Sahu Cloud when online (reply text leaves the phone). */
    val premiumVoice: Boolean = false,
    val speechEngine: SpeechEngine = SpeechEngine.AUTO,
    /** Allow Google's online recognizer when no on-device one exists (voice audio is sent to Google). */
    val googleOnlineStt: Boolean = false,
)

/** Wake sensitivity slider → keyword-spotter trigger threshold (lower threshold = triggers more easily). */
object WakeSensitivity {
    const val STRICT_THRESHOLD = 0.40f
    const val EAGER_THRESHOLD = 0.10f

    /** 0.5 → 0.25, sherpa-onnx's default. */
    fun threshold(sensitivity: Float): Float {
        val s = sensitivity.coerceIn(0f, 1f)
        return STRICT_THRESHOLD + (EAGER_THRESHOLD - STRICT_THRESHOLD) * s
    }
}

/** Non-brain user settings (SharedPreferences), observable. */
class SahuPrefs private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<UserPrefs> = _state.asStateFlow()

    /** Kept for existing callers. */
    val followUp: StateFlow<Boolean> get() = _followUp
    private val _followUp = MutableStateFlow(_state.value.followUp)

    fun setFollowUp(on: Boolean) = save { putBoolean("follow_up", on) }
    fun setOnboardingDone(done: Boolean) = save { putBoolean("onboarding_done", done) }
    fun setVoiceEngine(e: VoiceEngine) = save { putString("voice_engine", e.name) }
    fun setKokoroVoice(v: String) = save { putString("kokoro_voice", v) }
    fun setSpeechSpeed(x: Float) = save { putFloat("speech_speed", x.coerceIn(0.7f, 1.4f)) }
    fun setWakeSensitivity(x: Float) = save { putFloat("wake_sensitivity", x.coerceIn(0f, 1f)) }
    fun setDownloadOnMobileData(on: Boolean) = save { putBoolean("download_mobile", on) }
    fun setPremiumVoice(on: Boolean) = save { putBoolean("premium_voice", on) }
    fun setSpeechEngine(e: SpeechEngine) = save { putString("speech_engine", e.name) }
    fun setGoogleOnlineStt(on: Boolean) = save { putBoolean("google_online_stt", on) }

    /** "Delete all data": back to first-launch defaults (onboarding shows again). */
    fun clear() {
        prefs.edit().clear().apply()
        _state.value = load()
        _followUp.value = _state.value.followUp
    }

    private fun save(edit: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(edit).apply()
        _state.value = load()
        _followUp.value = _state.value.followUp
    }

    private fun load() = UserPrefs(
        followUp = prefs.getBoolean("follow_up", true),
        onboardingDone = prefs.getBoolean("onboarding_done", false),
        voiceEngine = prefs.getString("voice_engine", null)?.let { runCatching { VoiceEngine.valueOf(it) }.getOrNull() } ?: VoiceEngine.AUTO,
        kokoroVoice = prefs.getString("kokoro_voice", "af_heart") ?: "af_heart",
        speechSpeed = prefs.getFloat("speech_speed", 1.0f),
        wakeSensitivity = prefs.getFloat("wake_sensitivity", 0.5f),
        downloadOnMobileData = prefs.getBoolean("download_mobile", false),
        premiumVoice = prefs.getBoolean("premium_voice", false),
        speechEngine = prefs.getString("speech_engine", null)?.let { runCatching { SpeechEngine.valueOf(it) }.getOrNull() } ?: SpeechEngine.AUTO,
        googleOnlineStt = prefs.getBoolean("google_online_stt", false),
    )

    companion object {
        const val FILE = "sahu_prefs"
        @Volatile private var instance: SahuPrefs? = null
        fun get(context: Context): SahuPrefs = instance ?: synchronized(this) {
            instance ?: SahuPrefs(context.applicationContext).also { instance = it }
        }
    }
}
