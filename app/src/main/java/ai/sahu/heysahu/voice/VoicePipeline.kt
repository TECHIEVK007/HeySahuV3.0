package ai.sahu.heysahu.voice

import ai.sahu.heysahu.brain.BrainException
import ai.sahu.heysahu.brain.BrainOut
import ai.sahu.heysahu.brain.ReplySource
import ai.sahu.heysahu.brain.ToolSpec
import ai.sahu.heysahu.brain.Persona
import ai.sahu.heysahu.core.Emotion
import ai.sahu.heysahu.core.EmotionRules
import ai.sahu.heysahu.core.Moods
import ai.sahu.heysahu.core.PermissionAsk
import ai.sahu.heysahu.core.SahuPrefs
import ai.sahu.heysahu.core.SpeechEngine
import ai.sahu.heysahu.core.WakeSensitivity
import ai.sahu.heysahu.safety.CrisisDetector
import ai.sahu.heysahu.safety.Helplines
import android.telephony.TelephonyManager
import java.util.Locale
import kotlinx.coroutines.withTimeoutOrNull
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
import ai.sahu.heysahu.core.SahuLog as Log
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
) : VoiceSession {
    private enum class Mode { WAITING, ASR, BUSY }

    @Volatile private var mode = Mode.WAITING
    @Volatile private var running = false
    @Volatile private var resetWake = false
    @Volatile private var talkRequested = false

    /** Why the next turn listens without a wake word or tap. */
    private enum class Listen { NONE, ANSWER, FOLLOW_UP }
    @Volatile private var nextListen = Listen.NONE
    /** "Let's talk": keep listening after every reply until silence or "bye". */
    @Volatile private var conversation = false
    private val prefs = SahuPrefs.get(context)
    @Volatile override var wakeEnabled = false
        set(value) {
            if (value && !field) resetWake = true
            field = value
        }
    /** Bumped on every turn start and cancel; work belonging to an older turn is dropped. */
    private val turn = AtomicInteger()
    /** Guards turn + mode changes together, so a cancel can't race the audio thread into a dead turn. */
    private val modeLock = Any()
    private var turnJob: Job? = null
    private var handlingMemory = false
    private var worker: Thread? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speakerInstance: TtsEngine? = null
    private val androidStt = AndroidSttEngine(context.applicationContext)
    /** Android reported en-IN missing this session; Auto uses sherpa from then on. */
    @Volatile private var languageMissing = false
    private val speaker: TtsEngine get() = speakerInstance ?: VoiceModels.tts(context).also { speakerInstance = it }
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
    override val isWaiting get() = mode == Mode.WAITING && !talkRequested

    /** Main thread, from the confirm card: answer the pending yes/no question as if it had been spoken. */
    override fun answer(yes: Boolean) = inject(if (yes) "yes" else "no")

    /** Main thread: handle [text] as if it had just been spoken (card buttons). Drops any listening in progress. */
    override fun inject(text: String) {
        val t = synchronized(modeLock) {
            mode = Mode.BUSY
            turn.incrementAndGet()
        }
        talkRequested = false
        nextListen = Listen.NONE
        respond(pretty(text), t)
    }

    /** Main thread. Start a turn now without a wake word, or cancel the turn in progress. [startConversation]: "Let's talk". */
    override fun talk(startConversation: Boolean) {
        if (mode == Mode.WAITING) {
            conversation = startConversation
            nextListen = if (startConversation) Listen.FOLLOW_UP else Listen.NONE
            talkRequested = true
        } else {
            cancelTurn()
        }
    }

    override fun start() {
        if (running) return
        running = true
        Brains.onInvalidate = { if (!handlingMemory) cancelTurn() }
        worker = thread(name = "sahu-voice") {
            try {
                AudioCaptureLease.withLease({ running }) {
                    try { loop() } finally {
                        // Clear old-session feedback before allowing a new capture to acquire the lease.
                        SahuBus.amplitude.value = 0f
                        SahuBus.wakeReady.value = false
                    }
                }
            } catch (t: Throwable) { // Recoverable Java/JNI load failures; native signals cannot be caught.
                if (t is CancellationException) throw t
                if (t !is Exception && t !is LinkageError) throw t
                Log.e(TAG, "voice pipeline failed", t)
                ai.sahu.heysahu.core.CrashJournal.record("voice worker", t)
                val friendly = if (t is IllegalStateException && t.message?.startsWith("Mic") == true) t.message!! else "Voice engine couldn't start"
                if (running) scope.launch { onFatal(friendly) }
            } finally {
                running = false
                SahuBus.amplitude.value = 0f
                SahuBus.wakeReady.value = false
            }
        }
    }

    /** Main thread. The audio thread notices within one read (~96 ms) and releases the mic itself. */
    override fun stop() {
        running = false
        Brains.onInvalidate = null
        turn.incrementAndGet()
        val hadActiveTurn = turnJob?.isActive == true
        turnJob?.cancel()
        scope.cancel() // discard queued wake/TTS callbacks before any native cleanup can fail
        memory.clearPending()
        actions.clearPending(ui)
        if (hadActiveTurn) ai.sahu.heysahu.core.recoverOperation("brain stop", { SahuBus.notice.value = it }) {
            Brains.get(context).cancel()
        }
        ai.sahu.heysahu.core.recoverOperation("voice output stop", { SahuBus.notice.value = it }) { speakerInstance?.stop() }
        // AudioCaptureLease stays held until the worker itself finishes releasing its recorder/native stream.
        worker = null
        SahuBus.speakLevel.value = null
    }
    private fun loop() {
        if (!running) return
        val asr by lazy { VoiceModels.asr(context) } // wake-only testing does not need the ASR model
        // Only load the wake model once wake listening is actually used; tap-to-talk alone doesn't need it.
        var wake: SherpaWakeEngine? = null
        // Null while Android's SpeechRecognizer owns the mic: never two mic users at once.
        var recorder: AudioRecord? = null
        try {
            val pcm = ShortArray(VoiceConfig.CHUNK)
            val buf = FloatArray(VoiceConfig.CHUNK)
            var myTurn = 0
            var turnAt = 0L
            var listenKind = Listen.NONE
            var trigger = ""
            var lastPartial = ""
            while (running) {
                val mic = recorder ?: (openMic() ?: break).also { recorder = it }
                val n = mic.read(pcm, 0, VoiceConfig.CHUNK)
                if (!running) break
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
                            val w = wake ?: SherpaWakeEngine(context.assets, WakeSensitivity.threshold(prefs.state.value.wakeSensitivity))
                                .also { wake = it; Log.i(TAG, "wake model loaded") }
                            if (resetWake) {
                                w.reset()
                                resetWake = false
                            }
                            detection = w.accept(samples)
                            SahuBus.wakeReady.value = true
                        }
                        if (detection != null && !wakeEnabled) continue // consent was withdrawn during native decode
                        // Onboarding demo: show that "Hey Sahu" was heard, but don't start a conversation.
                        if (detection != null && SahuBus.wakeDemo.value) {
                            val d = detection
                            scope.launch { onWake(d) }
                            continue
                        }
                        if (detection == null && !talkRequested) continue
                        talkRequested = false
                        myTurn = turn.incrementAndGet()
                        listenKind = if (detection != null) Listen.NONE else nextListen
                        nextListen = Listen.NONE
                        trigger = if (detection != null) "wake" else when (listenKind) {
                            Listen.FOLLOW_UP -> if (conversation) "conversation" else "follow-up"
                            Listen.ANSWER -> "answer"
                            Listen.NONE -> "tap"
                        }
                        turnAt = SystemClock.elapsedRealtime()
                        lastPartial = ""
                        val noSpeechMs = when {
                            listenKind != Listen.FOLLOW_UP -> VoiceConfig.NO_SPEECH_TIMEOUT_MS
                            conversation -> VoiceConfig.CONVERSATION_SILENCE_MS
                            else -> VoiceConfig.FOLLOW_UP_LISTEN_MS
                        }
                        val p = prefs.state.value
                        val stt = AndroidSttEngine.pick(context, p.speechEngine, p.googleOnlineStt, languageMissing)
                        SahuBus.sttName.value = stt.label
                        Log.i(TAG, "stt: ${stt.label}")
                        mode = Mode.ASR
                        val t = myTurn
                        onMain(t) {
                            detection?.let(onWake)
                            SahuBus.notice.value = null
                            SahuBus.caption.value = "Listening…"
                            SahuBus.set(SahuState.Listening)
                        }
                        if (stt == SttKind.SHERPA) {
                            asr.begin(noSpeechMs)
                            continue
                        }
                        closeMic(mic)
                        recorder = null
                        val trig = trigger
                        val at = turnAt
                        var first = true
                        val step = androidStt.listen(stt, noSpeechMs, stillCurrent = { running && turn.get() == t },
                            onPartial = { text ->
                                if (first) Log.i(TAG, "timing: $trig → first partial ${SystemClock.elapsedRealtime() - at} ms")
                                first = false
                                onMain(t) { SahuBus.caption.value = text }
                            },
                            onLevel = { SahuBus.amplitude.value = it },
                        )
                        if (step is AsrStep.Failed && step.languageMissing && p.speechEngine == SpeechEngine.AUTO) {
                            languageMissing = true
                            finishListening(step.copy(notice = "English (India) speech not installed · using offline speech"), t, listenKind, trigger)
                        } else finishListening(step, t, listenKind, trigger)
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
                            is AsrStep.Final -> finishListening(step.copy(text = pretty(step.text)), t, listenKind, trigger)
                            else -> finishListening(step, t, listenKind, trigger)
                        }
                    }
                    Mode.BUSY -> Unit // thinking/speaking: ignore the mic so Sahu doesn't hear itself
                }
            }
        } finally {
            try { recorder?.let(::closeMic) } finally { wake?.release() }
            Log.i(TAG, "stopped")
        }
    }

    /** Audio thread; null once stopped. Retries briefly: a just-destroyed SpeechRecognizer may still be letting go of the mic. */
    @SuppressLint("MissingPermission") // WakeService checks RECORD_AUDIO before starting the pipeline.
    private fun openMic(): AudioRecord? {
        repeat(MIC_OPEN_TRIES) {
            val r = AudioRecord(
                MediaRecorder.AudioSource.MIC, VoiceConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                max(AudioRecord.getMinBufferSize(VoiceConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), VoiceConfig.CHUNK * 2 * 2),
            )
            if (r.state == AudioRecord.STATE_INITIALIZED) {
                r.startRecording()
                if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) return r
            }
            closeMic(r)
            if (!running) return null
            Thread.sleep(150)
        }
        error("Mic is busy")
    }

    private fun closeMic(r: AudioRecord) {
        try { if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) r.stop() } finally { r.release() }
    }

    /** Audio thread: a final text, silence or a recognizer error ends listening for turn [t]. */
    private fun finishListening(step: AsrStep, t: Int, kind: Listen, trigger: String) {
        if (step is AsrStep.Partial || !setModeIf(t, Mode.BUSY)) return
        when (step) {
            is AsrStep.Final -> {
                Log.i(TAG, "timing: end of speech → final text ${step.finalizeMs} ms " +
                    "(${if (step.byTimeout) "hit ${VoiceConfig.MAX_UTTERANCE_MS} ms cap" else "after ${VoiceConfig.SILENCE_END_MS} ms silence"})")
                onMain(t) { respond(step.text, t) }
            }
            AsrStep.NoSpeech -> {
                Log.i(TAG, "no speech after $trigger")
                onMain(t) {
                    if (kind == Listen.FOLLOW_UP) {
                        conversation = false // silence ends a follow-up window or a conversation, quietly
                        endTurn()
                    } else {
                        memory.clearPending() // an unanswered question means no
                        actions.clearPending(ui)
                        endTurn(notice = "Didn’t catch that")
                    }
                }
            }
            is AsrStep.Failed -> {
                Log.w(TAG, "stt failed after $trigger: ${step.notice}")
                onMain(t) {
                    memory.clearPending()
                    actions.clearPending(ui)
                    conversation = false
                    endTurn(notice = step.notice)
                }
            }
            is AsrStep.Partial -> Unit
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
        val text = raw.trim()
        Log.i(TAG, "final: $text")
        SahuBus.caption.value = text
        SahuBus.set(SahuState.Thinking)

        turnJob = scope.launch {
            val brain = Brains.get(context)
            try {
                // Safety first, before anything else (pending questions included).
                if (CrisisDetector.isCrisis(text) { msg -> crisisCheck(brain, msg) }) return@launch respondToCrisis(text)
                if (conversation && GOODBYE.containsMatchIn(text.lowercase())) {
                    conversation = false
                    val said = speak(flowOf("Bye for now! Talk soon."))
                    store.saveTurn(text, said.text)
                    if (finishSpeaking(said)) endTurn()
                    return@launch
                }
                val emotion = emotionOf(brain, text)
                if (emotion != Emotion.NEUTRAL) SahuBus.setMood(Moods.forEmotion(emotion))

                // Answers to Sahu's questions, memory commands and rule-matched actions never reach the LLM.
                actions.answerPending(text, ui)?.let { return@launch finishAction(text, it) }
                SahuBus.replySource.value = ReplySource.ON_DEVICE.label // until the brain router picks a source
                val memoryReply = try {
                    handlingMemory = true
                    memory.handle(text)
                } finally { handlingMemory = false }
                memoryReply?.let { r ->
                    val said = speak(flowOf(r.speech))
                    store.saveTurn(text, said.text)
                    if (finishSpeaking(said)) afterReply(question = r.listenForAnswer)
                    return@launch
                }

                actions.handleRules(text, ui)?.let { return@launch finishAction(text, it) }

                val facts = store.search(text, 5)
                store.markUsed(facts)
                // A short note about how the user seems helps the reply's tone; history keeps the same text so the KV cache matches.
                val prompt = emotion.promptNote?.let { "($it) $text" } ?: text
                var call: BrainOut.Call? = null
                val said = speak(
                    brain.reply(Brains.history.toList(), prompt, facts.map { it.text }, toolSpecs).transformWhile { out ->
                        when (out) {
                            is BrainOut.Text -> { emit(out.text); true }
                            is BrainOut.Call -> { call = out; false } // stop generating; run it under the risk rules
                        }
                    }
                )
                call?.let { c ->
                    if (said.text.isEmpty()) speakerInstance?.stop() else if (!finishSpeaking(said)) return@launch
                    val o = actions.run(ToolCall(c.name, c.args), ui)
                    return@launch finishAction(text, o.copy(spoken = listOf(said.text, o.spoken).filter { it.isNotEmpty() }.joinToString(" ")))
                }
                if (said.text.isEmpty()) {
                    speakerInstance?.stop()
                    return@launch endTurn(notice = "No reply")
                }
                Brains.history += Turn(prompt, said.text)
                while (Brains.history.size > Brains.MAX_HISTORY) Brains.history.removeAt(0)
                // Ask the LLM about a memorable fact while the reply is still playing.
                val question = async { memory.suggest(brain, text) }
                val ok = finishSpeaking(said)
                val q = question.await()
                store.saveTurn(text, listOfNotNull(said.text, q).joinToString(" "))
                if (!ok) return@launch
                if (q == null) return@launch afterReply(question = false)
                if (finishSpeaking(speak(flowOf(q)))) afterReply(question = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: BrainException) {
                Log.w(TAG, "brain: ${e.userMessage}", e.cause)
                speakerInstance?.stop()
                if (e.setupRequired) {
                    // No spoken error/follow-up loop when the user intentionally skipped chat setup.
                    SahuBus.chatSetupRequired.value = true
                    endTurn(notice = "Chat setup needed · tap Set up chat")
                } else {
                    e.help?.let { SahuBus.brainHelp.value = it }
                    endTurn(notice = e.userMessage)
                }
            } catch (e: LinkageError) {
                Log.e(TAG, "Model runtime unavailable", e)
                endTurn(notice = "Model runtime could not load. Check model setup in Settings.")
            } catch (e: Exception) {
                Log.e(TAG, "turn failed", e)
                speakerInstance?.stop()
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
            afterReply(question = o.listenForAnswer)
        }
    }

    /** After a spoken reply: listen for the answer to a question, or (follow-up mode / conversation) for more. */
    private fun afterReply(question: Boolean) = endTurn(
        listen = when {
            question -> Listen.ANSWER
            conversation || prefs.followUp.value -> Listen.FOLLOW_UP
            else -> Listen.NONE
        }
    )

    /** One-word on-device check for ambiguous crisis phrases; null (= treat as crisis) if unavailable or slow. */
    private suspend fun crisisCheck(brain: ai.sahu.heysahu.brain.Brain, text: String): Boolean? =
        withTimeoutOrNull(3_000) { CrisisDetector.parseCheck(brain.complete(Persona.CRISIS_CHECK_PROMPT, "Message: \"$text\"")) }

    /** Calm, supportive, never ends the conversation: helpline card on screen, and Sahu keeps listening. */
    private suspend fun respondToCrisis(text: String) {
        Log.i(TAG, "crisis support shown")
        val helpline = Helplines.forCountry(country())
        memory.clearPending()
        actions.clearPending(ui)
        SahuBus.setMood(ai.sahu.heysahu.core.Mood.CARING)
        SahuBus.crisisHelpline.value = helpline
        SahuBus.replySource.value = ReplySource.ON_DEVICE.label
        val said = speak(flowOf(CrisisDetector.response(helpline)))
        store.saveTurn(text, said.text)
        Brains.history += Turn(text, said.text) // the brain sees this context on the next turn
        conversation = true // keep the conversation open (ends only on long silence or "bye")
        if (finishSpeaking(said)) endTurn(listen = Listen.FOLLOW_UP)
    }

    /** Keyword rules, then (only if they're unsure and the user talks about feelings) a quick one-word model tag. */
    private suspend fun emotionOf(brain: ai.sahu.heysahu.brain.Brain, text: String): Emotion {
        val byRules = EmotionRules.classify(text)
        if (byRules != Emotion.NEUTRAL || !EmotionRules.worthModelCheck(text)) return byRules
        return withTimeoutOrNull(1_500) { Emotion.fromTag(brain.complete(Persona.EMOTION_PROMPT, "Message: \"$text\"")) } ?: Emotion.NEUTRAL
    }

    private fun country(): String? =
        context.getSystemService(TelephonyManager::class.java)?.networkCountryIso?.takeIf { it.isNotBlank() }
            ?: Locale.getDefault().country.takeIf { it.isNotBlank() }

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
        speakerInstance?.stop()
        memory.clearPending()
        actions.clearPending(ui)
        conversation = false
        endTurn()
    }

    /** [listen]: start listening again right away (an answer to Sahu's question, or a follow-up). */
    private fun endTurn(notice: String? = null, listen: Listen = Listen.NONE) {
        if (notice != null) SahuBus.notice.value = notice
        SahuBus.speakLevel.value = null
        SahuBus.set(SahuState.Idle)
        resetWake = true
        if (listen != Listen.FOLLOW_UP) conversation = false
        synchronized(modeLock) { mode = Mode.WAITING }
        nextListen = listen
        if (listen != Listen.NONE) talkRequested = true else if (!wakeEnabled) onIdle()
    }

    private companion object {
        const val TAG = "SahuVoice"
        const val MIC_OPEN_TRIES = 5
        val GOODBYE = Regex("^(ok(ay)? )?(bye|goodbye|good bye|bye bye|see you|that's all|that is all|good night|stop talking|we're done)\\b")

        // The ASR model emits upper-case text without punctuation.
        fun pretty(text: String) = text.lowercase().replaceFirstChar { it.uppercase() }
    }
}
