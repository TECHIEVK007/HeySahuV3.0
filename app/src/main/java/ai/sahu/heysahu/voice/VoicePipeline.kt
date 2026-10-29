package ai.sahu.heysahu.voice

import ai.sahu.heysahu.brain.BrainException
import ai.sahu.heysahu.brain.Brains
import ai.sahu.heysahu.brain.SentenceSplitter
import ai.sahu.heysahu.brain.Turn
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.sqrt

/**
 * One AudioRecord, three modes: WAITING (KWS if wake is enabled) → ASR (streaming + VAD) → BUSY (thinking/speaking,
 * mic ignored) → WAITING. A turn starts from a wake word or from [talk]; [talk] during a turn cancels it.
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
    /** Bumped on every turn start and cancel; work belonging to an older turn is dropped. */
    private val turn = AtomicInteger()
    /** Guards turn + mode changes together, so a cancel can't race the audio thread into a dead turn. */
    private val modeLock = Any()
    private var turnJob: Job? = null
    private var worker: Thread? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val speaker = VoiceModels.tts(context) // process-wide; stopped, never shut down, per pipeline

    /** True between turns (nothing being heard, thought about or said). */
    val isWaiting get() = mode == Mode.WAITING && !talkRequested

    /** Main thread. Start a turn now without a wake word, or cancel the turn in progress. */
    fun talk() {
        if (mode == Mode.WAITING) talkRequested = true else cancelTurn()
    }

    fun start() {
        if (running) return
        running = true
        thread(name = "sahu-brain-preload") { Brains.preload(context) }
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

    /** Main thread. The audio thread notices within one read (~96 ms) and releases the mic itself. */
    fun stop() {
        running = false
        turn.incrementAndGet()
        turnJob?.cancel()
        Brains.get(context).cancel()
        worker?.join(500)
        worker = null
        scope.cancel()
        speaker.stop()
        SahuBus.speakLevel.value = null
    }

    @SuppressLint("MissingPermission") // WakeService checks RECORD_AUDIO before starting the pipeline.
    private fun loop() {
        val asr = VoiceModels.asr(context) // preloaded at app start; shared, never released
        // Only load the wake model once wake listening is actually used; tap-to-talk alone doesn't need it.
        var wake: SherpaWakeEngine? = null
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
            var myTurn = 0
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
                        myTurn = turn.incrementAndGet()
                        trigger = if (detection != null) "wake" else "tap"
                        turnAt = SystemClock.elapsedRealtime()
                        lastPartial = ""
                        asr.begin()
                        mode = Mode.ASR
                        val t = myTurn
                        onMain(t) {
                            detection?.let(onWake)
                            SahuBus.notice.value = null
                            SahuBus.caption.value = "Listening…"
                            SahuBus.set(SahuState.Listening)
                        }
                    }
                    Mode.ASR -> {
                        if (myTurn != turn.get()) continue // cancelled; mode is already WAITING
                        val t = myTurn
                        when (val step = asr.accept(samples)) {
                            is AsrStep.Partial -> if (step.text.isNotEmpty() && step.text != lastPartial) {
                                if (lastPartial.isEmpty()) Log.i(TAG, "timing: $trigger → first partial ${SystemClock.elapsedRealtime() - turnAt} ms")
                                lastPartial = step.text
                                onMain(t) { SahuBus.caption.value = pretty(step.text) }
                            }
                            is AsrStep.Final -> {
                                if (!setModeIf(t, Mode.BUSY)) continue
                                Log.i(TAG, "timing: end of speech → final text ${step.finalizeMs} ms " +
                                    "(${if (step.byTimeout) "hit ${VoiceConfig.MAX_UTTERANCE_MS} ms cap" else "after ${VoiceConfig.SILENCE_END_MS} ms silence"})")
                                onMain(t) { respond(step.text, t) }
                            }
                            AsrStep.NoSpeech -> {
                                if (!setModeIf(t, Mode.BUSY)) continue
                                Log.i(TAG, "no speech within ${VoiceConfig.NO_SPEECH_TIMEOUT_MS} ms of $trigger")
                                onMain(t) { endTurn(notice = "Didn’t catch that") }
                            }
                        }
                    }
                    Mode.BUSY -> Unit // thinking/speaking: ignore the mic so Sahu doesn't hear itself
                }
            }
        } finally {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            recorder.release()
            wake?.release()
            Log.i(TAG, "stopped")
        }
    }

    private fun setModeIf(t: Int, m: Mode): Boolean = synchronized(modeLock) {
        (turn.get() == t).also { if (it) mode = m }
    }

    /** Run on the main thread only if turn [t] is still current. */
    private fun onMain(t: Int, block: () -> Unit) {
        scope.launch { if (turn.get() == t) block() }
    }

    /** Main thread. Thinking until the first sentence is spoken, then Speaking while sentences keep streaming in. */
    private fun respond(raw: String, t: Int) {
        if (raw.isBlank()) return endTurn(notice = "Didn’t catch that")
        val text = pretty(raw)
        Log.i(TAG, "final: $text")
        SahuBus.caption.value = text
        SahuBus.set(SahuState.Thinking)

        turnJob = scope.launch {
            val brain = Brains.get(context)
            val spoken = StringBuilder()
            val reply = StringBuilder()
            val ttsEnd = CompletableDeferred<String?>()
            speaker.begin(
                onStart = { SahuBus.set(SahuState.Speaking(spoken.toString().trim())) },
                onWord = { SahuBus.wordPulse.value++ },
                onLevel = { SahuBus.speakLevel.value = it }, // any thread; StateFlow is thread-safe
                onEnd = { ttsEnd.complete(it) },
            )
            val say = { sentence: String ->
                spoken.append(sentence).append(' ')
                speaker.enqueue(sentence)
                if (SahuBus.state.value is SahuState.Speaking) SahuBus.caption.value = spoken.toString().trim()
            }
            try {
                val splitter = SentenceSplitter()
                brain.reply(Brains.history.toList(), text).collect { chunk ->
                    reply.append(chunk)
                    splitter.add(chunk).forEach(say)
                }
                splitter.flush()?.let(say)
                if (spoken.isEmpty()) {
                    speaker.stop()
                    return@launch endTurn(notice = "No reply")
                }
                Brains.history += Turn(text, reply.toString().trim())
                while (Brains.history.size > Brains.MAX_HISTORY) Brains.history.removeAt(0)
                speaker.finish()
                val err = ttsEnd.await()
                if (err != null) {
                    Log.w(TAG, "tts: $err")
                    SahuBus.set(SahuState.Error(err)) // the pill shows err
                    delay(VoiceConfig.ERROR_SHOW_MS)
                }
                endTurn()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BrainException) {
                Log.w(TAG, "brain: ${e.userMessage}", e.cause)
                speaker.stop()
                e.help?.let { SahuBus.brainHelp.value = it }
                endTurn(notice = e.userMessage)
            } catch (e: Exception) {
                Log.e(TAG, "brain failed", e)
                speaker.stop()
                SahuBus.set(SahuState.Error("Brain failed"))
                delay(VoiceConfig.ERROR_SHOW_MS)
                endTurn()
            }
        }
    }

    /** Main thread: stop listening / generating / speaking and go back to waiting. */
    private fun cancelTurn() {
        Log.i(TAG, "turn cancelled by tap")
        synchronized(modeLock) { turn.incrementAndGet() }
        turnJob?.cancel()
        turnJob = null
        Brains.get(context).cancel()
        speaker.stop()
        endTurn()
    }

    private fun endTurn(notice: String? = null) {
        if (notice != null) SahuBus.notice.value = notice
        SahuBus.speakLevel.value = null
        SahuBus.set(SahuState.Idle)
        resetWake = true
        synchronized(modeLock) { mode = Mode.WAITING }
        if (!wakeEnabled) onIdle()
    }

    private companion object {
        const val TAG = "SahuVoice"

        // The ASR model emits upper-case text without punctuation.
        fun pretty(text: String) = text.lowercase().replaceFirstChar { it.uppercase() }
    }
}
