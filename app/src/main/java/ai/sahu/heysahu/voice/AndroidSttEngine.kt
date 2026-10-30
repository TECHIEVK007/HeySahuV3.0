package ai.sahu.heysahu.voice

import ai.sahu.heysahu.core.SpeechEngine
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class SttKind(val label: String) { ON_DEVICE("Android on-device"), ONLINE("Google online"), SHERPA("sherpa offline") }

object SttSelect {
    /** [languageMissing]: Android said en-IN isn't installed this session; Auto then falls back to sherpa. */
    fun pick(choice: SpeechEngine, onDevice: Boolean, online: Boolean, allowOnline: Boolean, languageMissing: Boolean): SttKind = when {
        choice == SpeechEngine.SHERPA -> SttKind.SHERPA
        choice == SpeechEngine.AUTO && languageMissing -> SttKind.SHERPA
        onDevice -> SttKind.ON_DEVICE
        online && allowOnline -> SttKind.ONLINE // audio leaves the phone: only with the user's opt-in
        else -> SttKind.SHERPA
    }

    fun forError(code: Int): AsrStep = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> AsrStep.NoSpeech
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> AsrStep.Failed("No connection for speech")
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_AUDIO -> AsrStep.Failed("Mic is busy")
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> AsrStep.Failed("Microphone permission needed")
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            AsrStep.Failed("English (India) speech not installed · Settings › Speech", languageMissing = true)
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> AsrStep.Failed("Speech is busy · try again")
        else -> AsrStep.Failed("Speech recognition failed")
    }

    /** onRmsChanged dB (roughly -2..10) → 0..1 for the waveform. */
    fun level(rmsDb: Float): Float = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
}

/** Android SpeechRecognizer in en-IN. Called from the audio thread, which must have released its mic first. */
class AndroidSttEngine(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())

    /**
     * Blocks until a final result, an error, [noSpeechMs] without speech, or [stillCurrent] turning false.
     * The recognizer is destroyed (mic released) before this returns.
     */
    fun listen(kind: SttKind, noSpeechMs: Int, stillCurrent: () -> Boolean, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): AsrStep {
        val result = LinkedBlockingQueue<AsrStep>()
        val heard = AtomicBoolean(false)
        val start = SystemClock.elapsedRealtime()
        val readyAt = AtomicLong(0) // first onReadyForSpeech; the silence window counts from here
        fun silentFor(now: Long) = now - (readyAt.get().takeIf { it > 0 } ?: start)
        var recognizer: SpeechRecognizer? = null // main thread only
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { readyAt.compareAndSet(0, SystemClock.elapsedRealtime()) }
            override fun onBeginningOfSpeech() { heard.set(true) }
            override fun onRmsChanged(rmsdB: Float) = onLevel(SttSelect.level(rmsdB))
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) { result.offer(SttSelect.forError(error)) }
            override fun onResults(results: Bundle?) {
                val text = first(results)
                result.offer(if (text.isEmpty()) AsrStep.NoSpeech else AsrStep.Final(text, byTimeout = false, finalizeMs = 0))
            }
            override fun onPartialResults(partialResults: Bundle?) {
                first(partialResults).takeIf { it.isNotEmpty() }?.let { heard.set(true); onPartial(it) }
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
        main.post {
            try {
                val r = if (kind == SttKind.ON_DEVICE && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    else SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = r
                r.setRecognitionListener(listener)
                r.startListening(intent())
            } catch (e: Exception) {
                result.offer(AsrStep.Failed("Speech recognition failed"))
            }
        }
        val hardStop = SystemClock.elapsedRealtime() + noSpeechMs + VoiceConfig.MAX_UTTERANCE_MS + 5_000
        try {
            while (true) {
                result.poll(100, TimeUnit.MILLISECONDS)?.let { step ->
                    // Android gives up after its own ~5 s of silence; keep listening for the rest of our window (conversations wait 8 s).
                    if (step == AsrStep.NoSpeech && !heard.get() && silentFor(SystemClock.elapsedRealtime()) < noSpeechMs - 1_000) {
                        main.post { recognizer?.startListening(intent()) }
                    } else return step
                }
                if (!stillCurrent()) return AsrStep.NoSpeech // the caller drops it: the turn is gone
                val now = SystemClock.elapsedRealtime()
                if (!heard.get() && silentFor(now) > noSpeechMs) return AsrStep.NoSpeech
                if (now > hardStop) return AsrStep.Failed("Didn’t catch that") // recognizer never answered
            }
        } finally {
            onLevel(0f)
            val released = CountDownLatch(1)
            main.post {
                try { recognizer?.run { cancel(); destroy() } } finally { released.countDown() }
            }
            released.await(1, TimeUnit.SECONDS) // the wake mic reopens only after this
        }
    }

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    }

    private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()

    companion object {
        const val LANGUAGE = "en-IN"

        /** Android said en-IN isn't installed; Auto uses sherpa until the app restarts or Download is tapped. Process-wide: each tap builds a new pipeline. */
        @Volatile var languageMissing = false

        fun pick(context: Context, choice: SpeechEngine, allowOnline: Boolean, languageMissing: Boolean): SttKind = SttSelect.pick(
            choice,
            onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context),
            online = SpeechRecognizer.isRecognitionAvailable(context),
            allowOnline = allowOnline,
            languageMissing = languageMissing,
        )

        /**
         * Main thread. Android 13+: asks the on-device recognizer itself to fetch en-IN (its pack is separate from the
         * Google app's language screen). Older phones: opens the language-pack screens. False if nothing could be started.
         */
        fun downloadLanguage(context: Context): Boolean {
            languageMissing = false // try Android again on the next turn
            if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                try {
                    val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    r.triggerModelDownload(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE))
                    Handler(Looper.getMainLooper()).postDelayed({ r.destroy() }, 10_000) // let the service take the request before unbinding
                    return true
                } catch (_: Exception) { } // fall through to the screens
            }
            return openLanguagePacks(context)
        }

        /** Opens Google's offline speech language packs, else the system voice input settings. False if neither exists. */
        private fun openLanguagePacks(context: Context): Boolean = listOf(
            Intent().setClassName("com.google.android.googlequicksearchbox", "com.google.android.voicesearch.greco3.languagepack.InstallActivity"),
            Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS),
        ).any { i ->
            try { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
            catch (_: Exception) { false } // ActivityNotFound / SecurityException
        }
    }
}
