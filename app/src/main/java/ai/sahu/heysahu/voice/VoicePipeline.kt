package ai.sahu.heysahu.voice

import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuState
import ai.sahu.heysahu.wake.SherpaWakeEngine
import ai.sahu.heysahu.wake.WakeDetection
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.sqrt

/**
 * One AudioRecord, three modes: WAITING (KWS if wake is enabled) → ASR (streaming + VAD) → BUSY (thinking/speaking,
 * mic ignored) → WAITING. A turn starts from a wake word or from [talk].
 * Audio runs on its own thread; all SahuBus state changes happen on the main thread.
 */
class VoicePipeline(
    private val context: Context,
    private val onWake: (WakeDetection) -> Unit,
    /** Main thread: a turn ended and wake listening is off, so nothing is waiting for audio. */
    private val onIdle: () -> Unit,
    private val onFatal: (String) -> Unit,
) {
    private enum class Mode { WAITING, ASR, BUSY }

    @Volatile private var mode = Mode.WAITING
    @Volatile private var running = false
    @Volatile private var resetWake = false
    @Volatile private var talkRequested = false
    @Volatile var wakeEnabled = false
        set(value) {
            if (value && !field) resetWake = true
            field = value
        }
    private var worker: Thread? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val speaker = Speaker(context)

    /** True between turns (nothing being heard, thought about or said). */
    val isWaiting get() = mode == Mode.WAITING && !talkRequested

    /** Start a turn now without a wake word. Ignored mid-turn. */
    fun talk() {
        if (mode == Mode.WAITING) talkRequested = true
    }

    fun start() {
        if (running) return
        running = true
        worker = thread(name = "sahu-voice") {
            try {
                loop()
            } catch (e: Exception) {
                Log.e(TAG, "voice pipeline failed", e)
                if (running) scope.launch { onFatal(e.message ?: e.toString()) }
            } finally {
                running = false
                SahuBus.amplitude.value = 0f
            }
        }
    }

    /** Main thread. The audio thread notices within one read (~96 ms) and releases the mic and models itself. */
    fun stop() {
        running = false
        worker?.join(500)
        worker = null
        scope.cancel()
        speaker.shutdown()
    }

    @SuppressLint("MissingPermission") // WakeService checks RECORD_AUDIO before starting the pipeline.
    private fun loop() {
        val t0 = SystemClock.elapsedRealtime()
        val asr = SherpaAsr(context.assets)
        // Only load the wake model once wake listening is actually used; tap-to-talk alone doesn't need it.
        var wake: SherpaWakeEngine? = null
        Log.i(TAG, "ASR models loaded in ${SystemClock.elapsedRealtime() - t0} ms")
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, VoiceConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            max(AudioRecord.getMinBufferSize(VoiceConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), VoiceConfig.CHUNK * 2 * 2),
        )
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Mic is busy" }
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Mic is busy" }

            val pcm = ShortArray(VoiceConfig.CHUNK)
            val buf = FloatArray(VoiceConfig.CHUNK)
            var turnAt = 0L
            var trigger = ""
            var lastPartial = ""
            while (running) {
                val n = recorder.read(pcm, 0, VoiceConfig.CHUNK)
                check(n >= 0) { "Mic read failed ($n)" }
                if (n == 0) continue
                var sumSq = 0.0
                for (i in 0 until n) {
                    val v = pcm[i] / 32768f
                    buf[i] = v
                    sumSq += v * v
                }
                val samples = if (n == VoiceConfig.CHUNK) buf else buf.copyOf(n)
                SahuBus.amplitude.value = VoiceConfig.level(sqrt(sumSq / n))

                when (mode) {
                    Mode.WAITING -> {
                        var detection: WakeDetection? = null
                        if (wakeEnabled) {
                            val w = wake ?: SherpaWakeEngine(context.assets).also { wake = it; Log.i(TAG, "wake model loaded") }
                            if (resetWake) {
                                w.reset()
                                resetWake = false
                            }
                            detection = w.accept(samples)
                        }
                        if (detection == null && !talkRequested) continue
                        talkRequested = false
                        trigger = if (detection != null) "wake" else "tap"
                        turnAt = SystemClock.elapsedRealtime()
                        lastPartial = ""
                        asr.begin()
                        mode = Mode.ASR
                        scope.launch {
                            detection?.let(onWake)
                            SahuBus.notice.value = null
                            SahuBus.caption.value = "Listening…"
                            SahuBus.set(SahuState.Listening)
                        }
                    }
                    Mode.ASR -> when (val step = asr.accept(samples)) {
                        is AsrStep.Partial -> if (step.text.isNotEmpty() && step.text != lastPartial) {
                            if (lastPartial.isEmpty()) Log.i(TAG, "timing: $trigger → first partial ${SystemClock.elapsedRealtime() - turnAt} ms")
                            lastPartial = step.text
                            scope.launch { SahuBus.caption.value = pretty(step.text) }
                        }
                        is AsrStep.Final -> {
                            mode = Mode.BUSY
                            Log.i(TAG, "timing: end of speech → final text ${step.finalizeMs} ms " +
                                "(${if (step.byTimeout) "hit ${VoiceConfig.MAX_UTTERANCE_MS} ms cap" else "after ${VoiceConfig.SILENCE_END_MS} ms silence"})")
                            scope.launch { respond(step.text) }
                        }
                        AsrStep.NoSpeech -> {
                            mode = Mode.BUSY
                            Log.i(TAG, "no speech within ${VoiceConfig.NO_SPEECH_TIMEOUT_MS} ms of $trigger")
                            scope.launch { endTurn(notice = "Didn’t catch that") }
                        }
                    }
                    Mode.BUSY -> Unit // thinking/speaking: ignore the mic so Sahu doesn't hear itself
                }
            }
        } finally {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            recorder.release()
            wake?.release()
            asr.release()
            Log.i(TAG, "stopped")
        }
    }

    private suspend fun respond(raw: String) {
        if (raw.isBlank()) return endTurn(notice = "Didn’t catch that")
        val text = pretty(raw)
        Log.i(TAG, "final: $text")
        SahuBus.caption.value = text
        SahuBus.set(SahuState.Thinking)
        delay(VoiceConfig.THINKING_MS)
        val reply = "You said: $text"
        speaker.speak(
            reply,
            onStart = { SahuBus.set(SahuState.Speaking(reply)) },
            onWord = { SahuBus.wordPulse.value++ },
            onEnd = { err ->
                scope.launch {
                    if (err != null) {
                        Log.w(TAG, "tts: $err")
                        SahuBus.set(SahuState.Error(err)) // the pill shows err
                        delay(VoiceConfig.ERROR_SHOW_MS)
                    }
                    endTurn()
                }
            },
        )
    }

    private fun endTurn(notice: String? = null) {
        if (notice != null) SahuBus.notice.value = notice
        SahuBus.set(SahuState.Idle)
        resetWake = true
        mode = Mode.WAITING
        if (!wakeEnabled) onIdle()
    }

    private companion object {
        const val TAG = "SahuVoice"

        // The model emits upper-case text without punctuation.
        fun pretty(text: String) = text.lowercase().replaceFirstChar { it.uppercase() }
    }
}
