package ai.sahu.heysahu.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlin.concurrent.thread
import kotlin.math.max

class SherpaWakeEngine(private val context: Context) : WakeEngine {
    @Volatile private var running = false
    private var worker: Thread? = null

    override fun start(onWake: (WakeDetection) -> Unit, onError: (String) -> Unit) {
        if (running) return
        running = true
        worker = thread(name = "sahu-wake") {
            try {
                listen(onWake)
            } catch (e: Exception) {
                Log.e(TAG, "wake engine failed", e)
                if (running) onError(e.message ?: e.toString())
            } finally {
                running = false
            }
        }
    }

    override fun stop() {
        running = false
        worker?.join(2_000)
        worker = null
    }

    @SuppressLint("MissingPermission") // WakeService checks RECORD_AUDIO before starting the engine.
    private fun listen(onWake: (WakeDetection) -> Unit) {
        val dir = WakeConfig.MODEL_DIR
        val config = KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = WakeConfig.SAMPLE_RATE, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = "$dir/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                    decoder = "$dir/decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
                    joiner = "$dir/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                ),
                tokens = "$dir/tokens.txt",
                numThreads = WakeConfig.NUM_THREADS,
                modelType = "zipformer2",
            ),
            maxActivePaths = WakeConfig.MAX_ACTIVE_PATHS,
            keywordsFile = WakeConfig.KEYWORDS_FILE,
            keywordsScore = WakeConfig.DEFAULT_BOOST,
            keywordsThreshold = WakeConfig.DEFAULT_THRESHOLD,
            numTrailingBlanks = WakeConfig.NUM_TRAILING_BLANKS,
        )
        val kws = KeywordSpotter(context.assets, config)
        val keywordsText = context.assets.open(WakeConfig.KEYWORDS_FILE).bufferedReader().use { it.readText() }
        val stream = kws.createStream(WakeConfig.keywordsWithTuning(keywordsText))

        val chunk = WakeConfig.SAMPLE_RATE / 10 // 100 ms
        val minBuf = AudioRecord.getMinBufferSize(WakeConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, WakeConfig.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, chunk * 2 * 2),
        )
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
            recorder.startRecording()
            Log.i(TAG, "listening")
            val pcm = ShortArray(chunk)
            val samples = FloatArray(chunk)
            while (running) {
                val n = recorder.read(pcm, 0, chunk)
                check(n >= 0) { "Microphone read failed ($n)" }
                for (i in 0 until n) samples[i] = pcm[i] / 32768f
                stream.acceptWaveform(if (n == chunk) samples else samples.copyOf(n), WakeConfig.SAMPLE_RATE)
                while (kws.isReady(stream)) {
                    kws.decode(stream)
                    val result = kws.getResult(stream)
                    if (result.keyword.isNotEmpty()) {
                        kws.reset(stream) // required after each hit, or the same keyword keeps firing
                        val d = WakeDetection(
                            keyword = result.keyword,
                            tokens = result.tokens.toList(),
                            threshold = WakeConfig.threshold(result.keyword),
                            timeMillis = System.currentTimeMillis(),
                        )
                        Log.i(TAG, "wake: ${d.keyword} tokens=${d.tokens} threshold=${d.threshold} (no score exposed by sherpa-onnx)")
                        onWake(d)
                    }
                }
            }
        } finally {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            recorder.release()
            stream.release()
            kws.release()
            Log.i(TAG, "stopped")
        }
    }

    private companion object {
        const val TAG = "SahuWake"
    }
}
