package ai.sahu.heysahu.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Placeholder voice output via Android TextToSpeech. Callbacks arrive on the main thread; [speak]'s onEnd always fires exactly once. */
class Speaker(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var ready: Boolean? = null // null while the engine is still initializing
    private val tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS && tts.setLanguage(Locale.US) >= TextToSpeech.LANG_AVAILABLE
        }
    }

    /** onEnd(null) on success, onEnd(short message) on failure. onWord fires as each word starts, if the engine reports ranges. */
    fun speak(text: String, onStart: () -> Unit, onWord: () -> Unit, onEnd: (String?) -> Unit) {
        when (ready) {
            null -> return onEnd("Voice still starting")
            false -> return onEnd("No English TTS voice")
            true -> Unit
        }
        val id = UUID.randomUUID().toString()
        val done = AtomicBoolean(false)
        val finish = { err: String? ->
            if (done.compareAndSet(false, true)) main.post {
                main.removeCallbacksAndMessages(id)
                onEnd(err)
            }
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId == id) main.post { if (!done.get()) onStart() }
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId == id) main.post { if (!done.get()) onWord() }
            }
            override fun onDone(utteranceId: String?) {
                if (utteranceId == id) finish(null)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == id) finish("Voice output failed")
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == id) finish("Voice output failed ($errorCode)")
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId == id) finish(null)
            }
        })
        // Watchdog: some engines never call back; don't let the state get stuck in Speaking.
        main.postAtTime({ tts.stop(); finish(null) }, id, SystemClock.uptimeMillis() + 3_000 + 120L * text.length)
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) finish("Voice output failed")
    }

    fun shutdown() {
        main.removeCallbacksAndMessages(null)
        tts.stop()
        tts.shutdown()
    }
}
