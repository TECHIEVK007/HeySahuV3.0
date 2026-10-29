package ai.sahu.heysahu.voice

import android.content.Context
import android.os.SystemClock
import ai.sahu.heysahu.core.SahuLog as Log

/** Speech models (and the voice output) that live for the whole process, so the first tap doesn't wait for (or lose words to) model loading. */
object VoiceModels {
    @Volatile private var asr: SherpaAsr? = null
    private var tts: TtsRouter? = null
    private var ttsContext: Context? = null

    /** Blocking on first call (~model load); MainActivity calls it from a background thread at startup. */
    fun asr(context: Context): SherpaAsr = asr ?: synchronized(this) {
        asr ?: run {
            val t0 = SystemClock.elapsedRealtime()
            SherpaAsr(context.applicationContext.assets).also {
                Log.i("SahuVoice", "ASR models loaded in ${SystemClock.elapsedRealtime() - t0} ms")
                asr = it
            }
        }
    }

    /** Main thread. Kokoro/Piper start loading in the background on first call. */
    fun tts(context: Context): TtsEngine {
        ttsContext = context.applicationContext
        return tts ?: TtsRouter(context.applicationContext).also { tts = it }
    }

    /** Main thread. After a voice model is installed/deleted or the engine setting changes: rebuilt on next use. */
    fun resetTts() {
        ttsContext?.let { ai.sahu.heysahu.service.WakeService.stopActive(it) }
        tts?.shutdown()
        tts = null
    }
}
