package ai.sahu.heysahu.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import ai.sahu.heysahu.core.SahuLog as Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Offline neural voice (Kokoro or Piper) via sherpa-onnx. A synth thread renders sentence N+1 while a playback
 * thread streams sentence N into one AudioTrack. Every queued item carries a session id; [stop] bumps it, so stale
 * audio is dropped and playback halts at once.
 */
class SherpaTts(
    private val dir: File,
    private val model: VoiceConfig.TtsModel,
    /** Kokoro speaker name (Settings); read per sentence so a change applies right away. */
    private val voice: () -> String = { VoiceConfig.KOKORO_VOICE },
    private val speed: () -> Float = { VoiceConfig.TTS_SPEED },
) : TtsEngine {
    override val name get() = if (model == VoiceConfig.TtsModel.KOKORO) "${model.label} ${voice()}" else model.label

    private enum class Load { LOADING, READY, FAILED }

    private sealed interface Item {
        val session: Int
    }
    private class Audio(override val session: Int, val samples: FloatArray) : Item
    private class End(override val session: Int) : Item

    private class Callbacks(val onStart: () -> Unit, val onLevel: (Float) -> Unit, val onEnd: (String?) -> Unit)

    private val main = Handler(Looper.getMainLooper())
    private val synth = Executors.newSingleThreadExecutor { Thread(it, "sahu-tts-synth") }
    private val queue = LinkedBlockingQueue<Item>()
    private val session = AtomicInteger()
    @Volatile private var load = Load.LOADING
    @Volatile private var callbacks: Callbacks? = null
    @Volatile private var firstQueuedAt = 0L
    @Volatile private var alive = true
    @Volatile private var paused = false
    private var tts: OfflineTts? = null // synth thread only
    @Volatile private var sampleRate = 0
    @Volatile private var track: AudioTrack? = null
    private fun sid() = if (model == VoiceConfig.TtsModel.KOKORO) {
        VoiceConfig.KOKORO_VOICES.indexOf(voice()).takeIf { it >= 0 } ?: VoiceConfig.KOKORO_VOICES.indexOf(VoiceConfig.KOKORO_VOICE)
    } else {
        VoiceConfig.PIPER_SPEAKER
    }
    private val player = thread(start = false, name = "sahu-tts-play") { playLoop() }

    /** Model loaded and nothing has failed; otherwise the router uses Android TTS. */
    val usable get() = load == Load.READY

    init {
        synth.execute { loadModel() }
    }

    override fun begin(onStart: () -> Unit, onWord: () -> Unit, onLevel: (Float) -> Unit, onEnd: (String?) -> Unit) {
        stop()
        callbacks = Callbacks(onStart, onLevel, onEnd)
        firstQueuedAt = 0L
        paused = false
    }

    override fun enqueue(text: String) {
        val s = session.get()
        if (firstQueuedAt == 0L) firstQueuedAt = SystemClock.elapsedRealtime()
        synth.execute { synthesize(text, s) }
    }

    override fun finish() {
        val s = session.get()
        synth.execute { if (session.get() == s) queue.put(End(s)) } // after every sentence queued before it
    }

    override fun stop() {
        session.incrementAndGet()
        callbacks = null
        queue.clear()
        track?.let {
            it.pause()
            it.flush()
        }
    }

    override fun pause() {
        paused = true
        track?.pause()
    }

    override fun resume() {
        if (!paused) return
        paused = false
        track?.play()
    }

    override fun shutdown() {
        stop()
        alive = false
        player.interrupt()
        synth.execute { tts?.release() }
        synth.shutdown()
    }

    private fun loadModel() {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val p = dir.absolutePath
            val modelConfig = when (model) {
                VoiceConfig.TtsModel.KOKORO -> OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = "$p/model.int8.onnx",
                        voices = "$p/voices.bin",
                        tokens = "$p/tokens.txt",
                        dataDir = "$p/espeak-ng-data",
                        lexicon = "$p/lexicon-us-en.txt,$p/lexicon-zh.txt",
                        dictDir = "$p/dict",
                    ),
                    numThreads = VoiceConfig.TTS_THREADS,
                )
                VoiceConfig.TtsModel.PIPER_AMY -> OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = "$p/en_US-amy-medium.onnx",
                        tokens = "$p/tokens.txt",
                        dataDir = "$p/espeak-ng-data",
                    ),
                    numThreads = VoiceConfig.TTS_THREADS,
                )
            }
            val t = OfflineTts(config = OfflineTtsConfig(model = modelConfig))
            tts = t
            sampleRate = t.sampleRate()
            load = Load.READY
            Log.i(TAG, "$name loaded in ${SystemClock.elapsedRealtime() - t0} ms, ${sampleRate} Hz, ${t.numSpeakers()} speakers")
        } catch (t: Throwable) {
            load = Load.FAILED
            Log.e(TAG, "$name failed to load; using Android TTS", t)
        }
    }

    private fun synthesize(text: String, s: Int) {
        if (session.get() != s) return
        val engine = tts ?: return fail(s, "Voice not loaded")
        val t0 = SystemClock.elapsedRealtime()
        var produced = 0
        try {
            val audio = engine.generateWithCallback(text, sid(), speed()) { chunk ->
                if (session.get() != s) {
                    0 // cancelled: stop generating
                } else {
                    queue.put(Audio(s, chunk.copyOf()))
                    produced += chunk.size
                    1
                }
            }
            // Some models return everything at the end instead of through the callback.
            if (produced == 0 && session.get() == s && audio.samples.isNotEmpty()) {
                queue.put(Audio(s, audio.samples))
                produced = audio.samples.size
            }
        } catch (t: Throwable) {
            Log.e(TAG, "synthesis failed", t)
            load = Load.FAILED // next turns fall back to Android TTS
            return fail(s, "Voice output failed")
        }
        val ms = SystemClock.elapsedRealtime() - t0
        val audioMs = produced * 1000L / max(sampleRate, 1)
        Log.i(TAG, "synth ${text.length} chars in $ms ms for $audioMs ms audio (RTF %.2f)".format(ms.toDouble() / max(audioMs, 1)))
    }

    private fun fail(s: Int, msg: String) {
        if (session.get() != s) return
        val cb = callbacks ?: return
        main.post { if (session.get() == s) { callbacks = null; cb.onEnd(msg) } }
    }

    private fun playLoop() {
        try {
            while (alive) playOne(queue.take())
        } catch (_: InterruptedException) {
            // shutdown
        } catch (e: Exception) {
            load = Load.FAILED
            Log.e(TAG, "Voice playback failed", e)
            val cb = callbacks
            main.post { cb?.onEnd?.invoke("Voice output failed; the next reply uses the system voice") }
        } finally {
            track?.release()
        }
    }

    private var current = -1
    private var started = false
    private var playEnd = 0L // uptime when the audio written so far finishes playing (player thread only)

    init {
        player.start() // after every field above is initialized
    }

    private fun playOne(item: Item) {
        val block = 1024
        run {
            if (item.session != session.get()) return
            if (item.session != current) {
                current = item.session
                started = false
                playEnd = 0L
            }
            val t = trackFor(sampleRate) ?: return
            when (item) {
                is Audio -> {
                    if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
                    if (!started) {
                        started = true
                        Log.i(TAG, "time to first audio ${SystemClock.elapsedRealtime() - firstQueuedAt} ms (first sentence queued → playing)")
                        callbacks?.let { cb -> main.post { if (session.get() == current) cb.onStart() } }
                    }
                    var off = 0
                    while (off < item.samples.size && item.session == session.get()) {
                        val n = minOf(block, item.samples.size - off)
                        var sum = 0.0
                        for (i in off until off + n) sum += item.samples[i] * item.samples[i]
                        callbacks?.onLevel?.invoke(VoiceConfig.level(sqrt(sum / n)))
                        // Non-blocking writes so stop() takes effect within a few ms.
                        var w = 0
                        while (paused && item.session == session.get()) {
                            Thread.sleep(20)
                            playEnd += 20 // the estimate moves with the pause
                        }
                        while (w < n && item.session == session.get()) {
                            val r = t.write(item.samples, off + w, n - w, AudioTrack.WRITE_NON_BLOCKING)
                            if (r < 0) break
                            if (r == 0) Thread.sleep(5) else w += r
                        }
                        val now = SystemClock.uptimeMillis()
                        playEnd = max(playEnd, now) + n * 1000L / sampleRate
                        off += n
                    }
                }
                is End -> {
                    t.stop() // plays out whatever is still buffered, even below the start threshold
                    while (item.session == session.get() && (paused || SystemClock.uptimeMillis() < playEnd + 120)) {
                        Thread.sleep(20)
                        if (paused) playEnd += 20
                    }
                    if (item.session == session.get()) {
                        val cb = callbacks
                        callbacks = null
                        cb?.onLevel?.invoke(0f)
                        if (cb != null) main.post { cb.onEnd(null) }
                    }
                }
            }
        }
    }

    private fun trackFor(rate: Int): AudioTrack? {
        if (rate <= 0) return null
        track?.let { if (it.sampleRate == rate) return it else it.release() }
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(max(minBuf, rate / 10 * 4)) // ~100 ms: small, so the mouth level stays close to what's heard
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (VoiceConfig.TTS_PITCH != 1f) {
            try {
                t.playbackParams = PlaybackParams().setPitch(VoiceConfig.TTS_PITCH)
            } catch (e: Exception) {
                Log.w(TAG, "pitch not supported on this device", e)
            }
        }
        track = t
        return t
    }

    private companion object {
        const val TAG = "SahuVoice"
    }
}
