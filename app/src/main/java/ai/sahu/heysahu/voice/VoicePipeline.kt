package ai.sahu.heysahu.voice

import ai.sahu.heysahu.brain.BrainException
import ai.sahu.heysahu.brain.BrainOut
import ai.sahu.heysahu.brain.ReplySource
import ai.sahu.heysahu.brain.ToolSpec
import ai.sahu.heysahu.core.PermissionAsk
import ai.sahu.heysahu.tools.ActionAgent
import ai.sahu.heysahu.tools.ActionUi
import ai.sahu.heysahu.tools.Actions
import ai.sahu.heysahu.tools.ConfirmCard
import ai.sahu.heysahu.tools.ToolCall
import ai.sahu.heysahu.brain.Brains
import ai.sahu.heysahu.brain.SentenceSplitter
import ai.sahu.heysahu.brain.Turn
import ai.sahu.heysahu.core.SahuBus
import ai.sahu.heysahu.core.SahuState
import ai.sahu.heysahu.memory.MemoryAgent
import ai.sahu.heysahu.memory.MemoryStore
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
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformWhile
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
    private val store = MemoryStore.get(context)
    private val memory = MemoryAgent.get(context)
    private val actions = Actions.agent(context)
    private val toolSpecs = Actions.registry(context).tools.map { t ->
        ToolSpec(t.name, t.description, t.parameters.map { Triple(it.name, it.description, it.required) })
    }
    private val ui = object : ActionUi {
        override suspend fun say(text: String): String? = speak(flowOf(text)).end.await()
        override fun showCard(card: ConfirmCard?) { SahuBus.confirmCard.value = card }
        override fun askPermission(permission: String, why: String) { SahuBus.permissionAsk.value = PermissionAsk(permission, why) }
    }

    /** True between turns (nothing being heard, thought about or said). */
    val isWaiting get() = mode == Mode.WAITING && !talkRequested

    /** Main thread, from the confirm card: answer the pending yes/no question as if it had been spoken. */
    fun answer(yes: Boolean) {
        val t = synchronized(modeLock) {
            mode = Mode.BUSY
            turn.incrementAndGet() // drops any listening already in progress for the answer
        }
        talkRequested = false
        respond(if (yes) "yes" else "no", t)
    }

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
                                onMain(t) {
                                    memory.clearPending() // an unanswered question means no
                                    actions.clearPending(ui)
                                    endTurn(notice = "Didn’t catch that")
                                }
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
            try {
                // Answers to Sahu's questions, memory commands and rule-matched actions never reach the LLM.
                actions.answerPending(text, ui)?.let { return@launch finishAction(text, it) }
                SahuBus.replySource.value = ReplySource.ON_DEVICE.label // until the brain router picks a source
                memory.handle(text)?.let { r ->
                    val said = speak(flowOf(r.speech))
                    store.saveTurn(text, said.text)
                    if (finishSpeaking(said)) endTurn(listenAgain = r.listenForAnswer)
                    return@launch
                }

                actions.handleRules(text, ui)?.let { return@launch finishAction(text, it) }

                val facts = store.search(text, 5)
                store.markUsed(facts)
                var call: BrainOut.Call? = null
                val said = speak(
                    brain.reply(Brains.history.toList(), text, facts.map { it.text }, toolSpecs).transformWhile { out ->
                        when (out) {
                            is BrainOut.Text -> { emit(out.text); true }
                            is BrainOut.Call -> { call = out; false } // stop generating; run it under the risk rules
                        }
                    }
                )
                call?.let { c ->
                    if (said.text.isEmpty()) speaker.stop() else if (!finishSpeaking(said)) return@launch
                    val o = actions.run(ToolCall(c.name, c.args), ui)
                    return@launch finishAction(text, o.copy(spoken = listOf(said.text, o.spoken).filter { it.isNotEmpty() }.joinToString(" ")))
                }
                if (said.text.isEmpty()) {
                    speaker.stop()
                    return@launch endTurn(notice = "No reply")
                }
                Brains.history += Turn(text, said.text)
                while (Brains.history.size > Brains.MAX_HISTORY) Brains.history.removeAt(0)
                // Ask the LLM about a memorable fact while the reply is still playing.
                val question = async { memory.suggest(brain, text) }
                val ok = finishSpeaking(said)
                val q = question.await()
                store.saveTurn(text, listOfNotNull(said.text, q).joinToString(" "))
                if (!ok) return@launch
                if (q == null) return@launch endTurn()
                if (finishSpeaking(speak(flowOf(q)))) endTurn(listenAgain = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: BrainException) {
                Log.w(TAG, "brain: ${e.userMessage}", e.cause)
                speaker.stop()
                e.help?.let { SahuBus.brainHelp.value = it }
                endTurn(notice = e.userMessage)
            } catch (e: Exception) {
                Log.e(TAG, "turn failed", e)
                speaker.stop()
                SahuBus.set(SahuState.Error("Brain failed"))
                delay(VoiceConfig.ERROR_SHOW_MS)
                endTurn()
            }
        }
    }

    private suspend fun finishAction(userText: String, o: ActionAgent.Outcome) {
        SahuBus.replySource.value = ReplySource.ON_DEVICE.label // tools always run on the phone
        store.saveTurn(userText, o.spoken)
        if (o.ttsError != null) {
            Log.w(TAG, "tts: ${o.ttsError}")
            SahuBus.set(SahuState.Error(o.ttsError))
            delay(VoiceConfig.ERROR_SHOW_MS)
            endTurn()
        } else {
            endTurn(listenAgain = o.listenForAnswer)
        }
    }

    private class Said(val text: String, val end: CompletableDeferred<String?>)

    /** Speaks [chunks] sentence by sentence as they arrive (Thinking until audio starts, then Speaking). Returns once all text is queued. */
    private suspend fun speak(chunks: Flow<String>): Said {
        val spoken = StringBuilder()
        val end = CompletableDeferred<String?>()
        speaker.begin(
            onStart = { SahuBus.set(SahuState.Speaking(spoken.toString().trim())) },
            onWord = { SahuBus.wordPulse.value++ },
            onLevel = { SahuBus.speakLevel.value = it }, // any thread; StateFlow is thread-safe
            onEnd = { end.complete(it) },
        )
        val say = { sentence: String ->
            spoken.append(sentence).append(' ')
            speaker.enqueue(sentence)
            if (SahuBus.state.value is SahuState.Speaking) SahuBus.caption.value = spoken.toString().trim()
        }
        val splitter = SentenceSplitter()
        chunks.collect { splitter.add(it).forEach(say) }
        splitter.flush()?.let(say)
        if (spoken.isNotEmpty()) speaker.finish()
        return Said(spoken.toString().trim(), end)
    }

    /** Waits for playback to end. On a TTS error shows it, ends the turn and returns false. */
    private suspend fun finishSpeaking(said: Said): Boolean {
        val err = said.end.await() ?: return true
        Log.w(TAG, "tts: $err")
        SahuBus.set(SahuState.Error(err)) // the pill shows err
        delay(VoiceConfig.ERROR_SHOW_MS)
        endTurn()
        return false
    }

    /** Main thread: stop listening / generating / speaking and go back to waiting. */
    private fun cancelTurn() {
        Log.i(TAG, "turn cancelled by tap")
        synchronized(modeLock) { turn.incrementAndGet() }
        turnJob?.cancel()
        turnJob = null
        Brains.get(context).cancel()
        speaker.stop()
        memory.clearPending()
        actions.clearPending(ui)
        endTurn()
    }

    /** [listenAgain]: Sahu asked a question, so start listening for the answer right away. */
    private fun endTurn(notice: String? = null, listenAgain: Boolean = false) {
        if (notice != null) SahuBus.notice.value = notice
        SahuBus.speakLevel.value = null
        SahuBus.set(SahuState.Idle)
        resetWake = true
        synchronized(modeLock) { mode = Mode.WAITING }
        if (listenAgain) talkRequested = true else if (!wakeEnabled) onIdle()
    }

    private companion object {
        const val TAG = "SahuVoice"

        // The ASR model emits upper-case text without punctuation.
        fun pretty(text: String) = text.lowercase().replaceFirstChar { it.uppercase() }
    }
}
