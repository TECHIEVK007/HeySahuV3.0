package ai.sahu.heysahu.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import ai.sahu.heysahu.core.SahuLog as Log
import java.util.Locale

/**
 * System TextToSpeech: an installed Indian English female voice when there is one (the default voice then), US English
 * otherwise. Mouth follows word callbacks. [onReady] runs on the main thread once the engine has initialized.
 */
class AndroidTts(
    context: Context,
    private val speed: () -> Float = { VoiceConfig.TTS_SPEED },
    onReady: () -> Unit = {},
) : TtsEngine {
    override val name get() = if (indianVoice) "Android TTS en-IN" else "Android TTS"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var ready: Boolean? = null // null while the engine is still initializing
    /** An en-IN female voice is installed and in use. */
    @Volatile var indianVoice = false
        private set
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
        val early = ArrayList<String>() // sentences that arrived before the engine finished starting
    }

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS
            indianVoice = ok && runCatching { indianFemale(tts.voices.orEmpty()) }.getOrNull()?.let { tts.setVoice(it) == TextToSpeech.SUCCESS } == true
            ready = ok && (indianVoice || tts.setLanguage(Locale.US) >= TextToSpeech.LANG_AVAILABLE)
            tts.setSpeechRate(VoiceConfig.TTS_SPEED)
            tts.setPitch(VoiceConfig.TTS_PITCH)
            main.post(onReady)
            main.post { session?.let(::flushEarly) }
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

    override fun begin(onStart: () -> Unit, onWord: () -> Unit, onLevel: (Float) -> Unit, onEnd: (String?) -> Unit) {
        if (ready == true) tts.setSpeechRate(speed())
        stop()
        session = Session(++nextSessionId, onStart, onWord, onEnd)
    }

    override fun enqueue(text: String) {
        val s = session ?: return
        when (ready) {
            null -> {
                // The first reply after launch can arrive before onInit: hold it, but don't wait forever.
                if (s.early.isEmpty()) main.postAtTime({ if (ready == null) end(s, "Voice still starting") }, WATCHDOG, SystemClock.uptimeMillis() + START_TIMEOUT_MS)
                s.early += text
                return
            }
            false -> return end(s, "No English TTS voice")
            true -> Unit
        }
        speak(s, text)
    }

    /** Main thread, once the engine is up: speak what [enqueue] held back. */
    private fun flushEarly(s: Session) {
        if (s.ended || s.early.isEmpty()) return
        main.removeCallbacksAndMessages(WATCHDOG)
        if (ready != true) return end(s, "No English TTS voice")
        tts.setSpeechRate(speed())
        val texts = s.early.toList()
        s.early.clear()
        texts.forEach { if (!s.ended) speak(s, it) }
        if (s.finished && s.done == s.queued && !s.ended) end(s, null)
    }

    private fun speak(s: Session, text: String) {
        val id = "${s.id}-${s.queued++}"
        s.pending[id] = text.length
        if (tts.speak(text, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) end(s, "Voice output failed") else armWatchdog(s)
    }

    override fun finish() {
        val s = session ?: return
        s.finished = true
        if (s.done == s.queued && s.early.isEmpty()) end(s, null)
    }

    override fun stop() {
        session?.ended = true
        session = null
        main.removeCallbacksAndMessages(WATCHDOG)
        tts.stop()
    }

    /** System TTS can't hold mid-sentence: end this reply instead (the turn finishes normally). */
    override fun pause() {
        val s = session ?: return
        tts.stop()
        end(s, null)
    }

    override fun resume() = Unit

    override fun shutdown() {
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

    companion object {
        private const val TAG = "SahuVoice"
        private val WATCHDOG = Any()
        private const val START_TIMEOUT_MS = 5_000L
        /** Google's en-IN female voices. Engines don't report gender, so other voices count only if named "female". */
        private val FEMALE_IN = listOf("en-in-x-ahp", "en-in-x-cxx", "en-in-x-ena", "en-in-language")

        /** An installed (works offline) en-IN voice known to be female, or null. */
        fun indianFemale(voices: Collection<Voice>): Voice? = voices
            .filter { it.locale.language == "en" && it.locale.country == "IN" && !it.isNetworkConnectionRequired }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .firstOrNull { v -> v.name.lowercase().let { n -> "female" in n || FEMALE_IN.any { n.startsWith(it) } } }
    }
}
