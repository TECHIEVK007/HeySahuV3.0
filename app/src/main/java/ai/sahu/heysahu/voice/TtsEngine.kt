package ai.sahu.heysahu.voice

import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.core.DeviceProfile
import ai.sahu.heysahu.core.SahuBus
import android.content.Context
import android.util.Log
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
    fun shutdown()
}

/** Uses the sherpa voice when it's loaded and healthy, the system TTS otherwise. Engine is chosen per turn. */
class TtsRouter(context: Context) : TtsEngine {
    private val android = AndroidTts(context)
    private val sherpa: SherpaTts? = run {
        val dir = context.getExternalFilesDir("models")
        val model = pickModel(DeviceProfile.read(context).tier) { File(dir, it.dir).isDirectory }
        if (model == null) {
            Log.i("SahuVoice", "no sherpa voice in $dir; using Android TTS")
            null
        } else {
            SherpaTts(File(dir, model.dir), model)
        }
    }
    private var current: TtsEngine = android

    override val name get() = current.name

    override fun begin(onStart: () -> Unit, onWord: () -> Unit, onLevel: (Float) -> Unit, onEnd: (String?) -> Unit) {
        current.stop()
        current = sherpa?.takeIf { it.usable } ?: android
        SahuBus.ttsName.value = current.name
        current.begin(onStart, onWord, onLevel, onEnd)
    }

    override fun enqueue(text: String) = current.enqueue(text)
    override fun finish() = current.finish()
    override fun stop() = current.stop()

    override fun shutdown() {
        android.shutdown()
        sherpa?.shutdown()
    }

    companion object {
        /** COMMAND_ONLY phones prefer the light Piper voice; everyone else Kokoro. Falls back to whichever is installed. */
        fun pickModel(tier: BrainTier, installed: (VoiceConfig.TtsModel) -> Boolean): VoiceConfig.TtsModel? {
            val order = if (tier == BrainTier.COMMAND_ONLY) {
                listOf(VoiceConfig.TtsModel.PIPER_AMY, VoiceConfig.TtsModel.KOKORO)
            } else {
                listOf(VoiceConfig.TtsModel.KOKORO, VoiceConfig.TtsModel.PIPER_AMY)
            }
            return order.firstOrNull(installed)
        }
    }
}
