package ai.sahu.heysahu.voice

import ai.sahu.heysahu.BuildConfig
import ai.sahu.heysahu.brain.BrainRouter
import ai.sahu.heysahu.brain.CloudSettings
import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.core.DeviceProfile
import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuPrefs
import ai.sahu.heysahu.core.VoiceEngine
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import ai.sahu.heysahu.core.SahuLog as Log
import java.io.File

/**
 * Sentence-streaming voice output. Main thread: [begin] → [enqueue]… → [finish]; [stop] cancels silently.
 * Callbacks: onStart once audio starts, onEnd exactly once per session (unless stopped) with null or a short error.
 * Mouth: engines call onWord per spoken word (if they know words) or onLevel with the 0..1 level of the audio playing.
 */
interface TtsEngine {
    val name: String
    fun begin(onStart: () -> Unit, onWord: () -> Unit, onLevel: (Float) -> Unit, onEnd: (String?) -> Unit)
    fun enqueue(text: String)
    fun finish()
    fun stop()
    /** Audio focus lost for a while: hold playback. Engines that can't hold end the session instead. */
    fun pause()
    fun resume()
    fun shutdown()
}

/**
 * Engine chosen per turn: the premium cloud voice when it's on and the phone is online (it falls back by itself),
 * otherwise the offline voice: the sherpa voice when it's loaded and healthy, the system TTS otherwise.
 * Holds transient audio focus while a reply is in progress so music ducks or pauses.
 */
class TtsRouter(private val context: Context) : TtsEngine {
    private val prefs = SahuPrefs.get(context)
    private var closed = false
    private var sherpa: SherpaTts? = null
    // Auto's default is the system en-IN female voice; a sherpa voice is loaded only without one (or when chosen).
    private val android: AndroidTts = AndroidTts(context, { prefs.state.value.speechSpeed }) {
        if (!closed && (prefs.state.value.voiceEngine != VoiceEngine.AUTO || !android.indianVoice)) sherpa = loadSherpa()
    }
    private var cloud: CloudTts? = null
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setWillPauseWhenDucked(true) // speech shouldn't be ducked under something else; pause instead
        .setOnAudioFocusChangeListener(::onFocusChange, Handler(Looper.getMainLooper()))
        .build()
    private var onEnd: ((String?) -> Unit)? = null

    private fun loadSherpa(): SherpaTts? {
        val dir = ai.sahu.heysahu.models.ModelManager.dir(context)
        val model = pickModel(DeviceProfile.read(context).tier, prefs.state.value.voiceEngine) { model -> ai.sahu.heysahu.models.ModelCatalog.ALL.firstOrNull { it.target == model.dir }?.let { ai.sahu.heysahu.models.ModelManager.isInstalled(context, it) } == true }
        return if (model == null) {
            Log.i("SahuVoice", "no sherpa voice in $dir; using Android TTS")
            null
        } else {
            SherpaTts(File(dir, model.dir), model, voice = { prefs.state.value.kokoroVoice }, speed = { prefs.state.value.speechSpeed })
        }
    }

    private fun offline(): TtsEngine = sherpa?.takeIf { it.usable } ?: android

    private fun cloud(): CloudTts = cloud
        ?: CloudTts(BuildConfig.SAHU_CLOUD_URL, BuildConfig.SAHU_CLOUD_TOKEN, CloudSettings.get(context).installId(), ::offline).also { cloud = it }
    private var current: TtsEngine = android

    override val name get() = current.name

    override fun begin(onStart: () -> Unit, onWord: () -> Unit, onLevel: (Float) -> Unit, onEnd: (String?) -> Unit) {
        stop()
        val premium = CloudTts.useCloud(prefs.state.value.premiumVoice, BuildConfig.SAHU_CLOUD_URL, BrainRouter.isOnline(context))
        current = if (premium) cloud() else offline()
        SahuBus.ttsName.value = current.name
        this.onEnd = onEnd
        current.begin(onStart, onWord, onLevel) { err -> end(err) }
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.w(TAG, "audio focus denied (call in progress?)")
            current.stop()
            end("Audio is busy")
        }
    }

    override fun enqueue(text: String) = current.enqueue(text)
    override fun finish() = current.finish()

    override fun stop() {
        current.stop()
        onEnd = null
        audio.abandonAudioFocusRequest(focus)
    }

    override fun pause() = current.pause()
    override fun resume() = current.resume()

    private fun end(err: String?) {
        val cb = onEnd ?: return
        onEnd = null
        audio.abandonAudioFocusRequest(focus)
        cb(err)
    }

    private fun onFocusChange(change: Int) {
        if (onEnd == null) return
        Log.i(TAG, "audio focus change $change")
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { // permanent: end the reply so the turn can't hang
                current.stop()
                end(null)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> current.pause()
            AudioManager.AUDIOFOCUS_GAIN -> current.resume()
        }
    }

    override fun shutdown() {
        closed = true
        android.shutdown()
        sherpa?.shutdown()
        cloud?.shutdown()
    }

    companion object {
        private const val TAG = "SahuVoice"

        /**
         * The user's choice if installed; AUTO: COMMAND_ONLY phones prefer the light Piper voice, everyone else Kokoro,
         * falling back to whichever is installed. SYSTEM (or nothing installed) → null = Android TTS.
         */
        fun pickModel(
            tier: BrainTier,
            preference: VoiceEngine = VoiceEngine.AUTO,
            installed: (VoiceConfig.TtsModel) -> Boolean,
        ): VoiceConfig.TtsModel? {
            when (preference) {
                VoiceEngine.SYSTEM -> return null
                VoiceEngine.KOKORO -> if (installed(VoiceConfig.TtsModel.KOKORO)) return VoiceConfig.TtsModel.KOKORO
                VoiceEngine.PIPER -> if (installed(VoiceConfig.TtsModel.PIPER_AMY)) return VoiceConfig.TtsModel.PIPER_AMY
                VoiceEngine.AUTO -> Unit
            }
            val order = if (tier == BrainTier.COMMAND_ONLY) {
                listOf(VoiceConfig.TtsModel.PIPER_AMY, VoiceConfig.TtsModel.KOKORO)
            } else {
                listOf(VoiceConfig.TtsModel.KOKORO, VoiceConfig.TtsModel.PIPER_AMY)
            }
            return order.firstOrNull(installed)
        }
    }
}
