package ai.sahu.heysahu.wake

import ai.sahu.heysahu.voice.VoiceConfig
import android.content.res.AssetManager
import ai.sahu.heysahu.core.SahuLog as Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/** [threshold]: from the Settings sensitivity slider (WakeSensitivity); null = per-word defaults in WakeConfig. */
class SherpaWakeEngine(assets: AssetManager, private val threshold: Float? = null) : WakeEngine {
    private val kws: KeywordSpotter
    private val stream: com.k2fsa.sherpa.onnx.OnlineStream

    init {
        val dir = WakeConfig.MODEL_DIR
        kws = KeywordSpotter(
            assets,
            KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = VoiceConfig.SAMPLE_RATE, featureDim = 80),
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
            ),
        )
        val keywordsText = assets.open(WakeConfig.KEYWORDS_FILE).bufferedReader().use { it.readText() }
        stream = kws.createStream(WakeConfig.keywordsWithTuning(keywordsText, threshold))
    }

    override fun accept(samples: FloatArray): WakeDetection? {
        stream.acceptWaveform(samples, VoiceConfig.SAMPLE_RATE)
        while (kws.isReady(stream)) {
            kws.decode(stream)
            val result = kws.getResult(stream)
            if (result.keyword.isNotEmpty()) {
                kws.reset(stream) // required after each hit, or the same keyword keeps firing
                val d = WakeDetection(
                    keyword = result.keyword,
                    tokens = result.tokens.toList(),
                    threshold = threshold ?: WakeConfig.threshold(result.keyword),
                    timeMillis = System.currentTimeMillis(),
                )
                Log.i(TAG, "wake: ${d.keyword} tokens=${d.tokens} threshold=${d.threshold} (no score exposed by sherpa-onnx)")
                return d
            }
        }
        return null
    }

    override fun reset() = kws.reset(stream)

    override fun release() {
        stream.release()
        kws.release()
    }

    private companion object {
        const val TAG = "SahuWake"
    }
}
