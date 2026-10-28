package ai.sahu.heysahu.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * Placeholder voice output via Android TextToSpeech, fed sentence by sentence while the brain is still generating.
 * Use from the main thread: [begin] → [enqueue]… → [finish]; [stop] cancels silently.
 * Callbacks arrive on the main thread and onEnd fires exactly once per session (unless stopped).
 */
class Speaker(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var ready: Boolean? = null // null while the engine is still initializing
    private val tts: TextToSpeech
    private var session: Session? = null
    private var nextSessionId = 0

    private class Session(val id: Int, val onStart: () -> Unit, val onWord: () -> Unit, val onEnd: (String?) -> Unit) {
        var queued = 0
        var done = 0
        var started = false
        var finished = false
        var ended = false
        val pending = HashMap<String, Int>() // utterance id → text length, for the watchdog
    }

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS && tts.setLanguage(Locale.US) >= TextToSpeech.LANG_AVAILABLE
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = event(utteranceId) { s ->
                if (!s.started) {
                    s.started = true
                    s.onStart()
                }
                armWatchdog(s)
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) = event(utteranceId) { s ->
                s.onWord()
                armWatchdog(s)
            }
            override fun onDone(utteranceId: String?) = event(utteranceId) { s ->
                s.pending.remove(utteranceId)
                s.done++
                if (s.finished && s.done == s.queued) end(s, null) else armWatchdog(s)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = event(utteranceId) { end(it, "Voice output failed") }
            override fun onError(utteranceId: String?, errorCode: Int) = event(utteranceId) { end(it, "Voice output failed ($errorCode)") }
        })
    }

    /** onEnd(null) after the last queued sentence finishes, or onEnd(short message) on failure. onWord fires per word if the engine reports ranges. */
    fun begin(onStart: () -> Unit, onWord: () -> Unit, onEnd: (String?) -> Unit) {
        stop()
        session = Session(++nextSessionId, onStart, onWord, onEnd)
    }

    fun enqueue(text: String) {
        val s = session ?: return
        when (ready) {
            null -> return end(s, "Voice still starting")
            false -> return end(s, "No English TTS voice")
            true -> Unit
        }
        val id = "${s.id}-${s.queued++}"
        s.pending[id] = text.length
        if (tts.speak(text, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) end(s, "Voice output failed") else armWatchdog(s)
    }

    /** No more sentences are coming. */
    fun finish() {
        val s = session ?: return
        s.finished = true
        if (s.done == s.queued) end(s, null)
    }

    /** Cancel without calling onEnd. */
    fun stop() {
        session?.ended = true
        session = null
        main.removeCallbacksAndMessages(WATCHDOG)
        tts.stop()
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }

    private fun event(utteranceId: String?, block: (Session) -> Unit) {
        main.post {
            val s = session ?: return@post
            if (utteranceId?.startsWith("${s.id}-") == true && !s.ended) block(s)
        }
    }

    private fun end(s: Session, err: String?) {
        if (s.ended) return
        s.ended = true
        if (session === s) session = null
        main.removeCallbacksAndMessages(WATCHDOG)
        if (err != null) tts.stop()
        s.onEnd(err)
    }

    /** Some engines never call back; don't let the state get stuck in Speaking. Idle while waiting for the brain. */
    private fun armWatchdog(s: Session) {
        main.removeCallbacksAndMessages(WATCHDOG)
        if (s.pending.isEmpty()) return
        val budget = 3_000 + 120L * s.pending.values.sum()
        main.postAtTime({
            Log.w(TAG, "TTS watchdog fired")
            tts.stop()
            end(s, null)
        }, WATCHDOG, SystemClock.uptimeMillis() + budget)
    }

    private companion object {
        const val TAG = "SahuVoice"
        val WATCHDOG = Any()
    }
}
