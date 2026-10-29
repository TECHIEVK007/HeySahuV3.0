package ai.sahu.heysahu.voice

import android.content.res.AssetManager
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

sealed interface AsrStep {
    data class Partial(val text: String) : AsrStep
    /** [byTimeout] = hit MAX_UTTERANCE_MS instead of trailing silence. [finalizeMs] = end-of-speech → final text. */
    data class Final(val text: String, val byTimeout: Boolean, val finalizeMs: Long) : AsrStep
    data object NoSpeech : AsrStep
    /** Android recognizer error, shown in the status pill. [languageMissing]: en-IN pack not installed. */
    data class Failed(val notice: String, val languageMissing: Boolean = false) : AsrStep
}

/** Streaming zipformer ASR with Silero VAD deciding when the utterance ends. Not thread-safe; use from the audio thread. */
class SherpaAsr(assets: AssetManager) {
    private val recognizer = OnlineRecognizer(
        assets,
        OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = VoiceConfig.SAMPLE_RATE, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "${VoiceConfig.ASR_DIR}/encoder-epoch-99-avg-1.int8.onnx",
                    decoder = "${VoiceConfig.ASR_DIR}/decoder-epoch-99-avg-1.onnx",
                    joiner = "${VoiceConfig.ASR_DIR}/joiner-epoch-99-avg-1.int8.onnx",
                ),
                tokens = "${VoiceConfig.ASR_DIR}/tokens.txt",
                numThreads = VoiceConfig.ASR_THREADS,
                modelType = "zipformer",
            ),
            enableEndpoint = false, // VAD decides the end
            decodingMethod = "greedy_search",
        ),
    )
    private val vad = Vad(
        assets,
        VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = VoiceConfig.VAD_MODEL,
                threshold = VoiceConfig.VAD_THRESHOLD,
                minSilenceDuration = VoiceConfig.SILENCE_END_MS / 1000f,
                minSpeechDuration = VoiceConfig.VAD_MIN_SPEECH_S,
                windowSize = VoiceConfig.VAD_WINDOW,
                maxSpeechDuration = VoiceConfig.MAX_UTTERANCE_MS / 1000f + 1f,
            ),
            sampleRate = VoiceConfig.SAMPLE_RATE,
            numThreads = 1,
        ),
    )
    private var stream: OnlineStream? = null
    private var samplesSeen = 0L
    private var speechSeen = false

    private var noSpeechTimeoutMs = VoiceConfig.NO_SPEECH_TIMEOUT_MS

    /** [noSpeechTimeoutMs]: give up if no speech starts within this time (follow-ups and conversations differ). */
    fun begin(noSpeechTimeoutMs: Int = VoiceConfig.NO_SPEECH_TIMEOUT_MS) {
        this.noSpeechTimeoutMs = noSpeechTimeoutMs
        stream?.release()
        stream = recognizer.createStream("")
        vad.reset()
        samplesSeen = 0
        speechSeen = false
    }

    fun accept(chunk: FloatArray): AsrStep {
        val s = checkNotNull(stream) { "begin() not called" }
        s.acceptWaveform(chunk, VoiceConfig.SAMPLE_RATE)
        while (recognizer.isReady(s)) recognizer.decode(s)

        var i = 0
        while (i + VoiceConfig.VAD_WINDOW <= chunk.size) {
            vad.acceptWaveform(chunk.copyOfRange(i, i + VoiceConfig.VAD_WINDOW))
            i += VoiceConfig.VAD_WINDOW
        }
        if (vad.isSpeechDetected()) speechSeen = true
        samplesSeen += chunk.size
        val elapsedMs = samplesSeen * 1000 / VoiceConfig.SAMPLE_RATE

        // The VAD only completes a segment after SILENCE_END_MS of silence, so a queued segment = end of speech.
        val silenceEnded = speechSeen && !vad.empty()
        return when {
            silenceEnded || elapsedMs >= VoiceConfig.MAX_UTTERANCE_MS -> finish(s, byTimeout = !silenceEnded)
            !speechSeen && elapsedMs >= noSpeechTimeoutMs -> AsrStep.NoSpeech
            else -> AsrStep.Partial(recognizer.getResult(s).text.trim())
        }
    }

    private fun finish(s: OnlineStream, byTimeout: Boolean): AsrStep.Final {
        val t0 = SystemClock.elapsedRealtime()
        s.acceptWaveform(FloatArray(VoiceConfig.SAMPLE_RATE * VoiceConfig.TAIL_PADDING_MS / 1000), VoiceConfig.SAMPLE_RATE)
        s.inputFinished()
        while (recognizer.isReady(s)) recognizer.decode(s)
        val text = recognizer.getResult(s).text.trim()
        vad.clear()
        return AsrStep.Final(text, byTimeout, SystemClock.elapsedRealtime() - t0)
    }

    fun release() {
        stream?.release()
        recognizer.release()
        vad.release()
    }
}
