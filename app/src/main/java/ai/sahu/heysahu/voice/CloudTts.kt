package ai.sahu.heysahu.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import ai.sahu.heysahu.core.SahuLog as Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Premium cloud voice (ElevenLabs via Sahu Cloud's /v1/tts). Each sentence streams back as 16-bit PCM into one
 * AudioTrack; the mouth follows the PCM level. If a sentence fails (429, no audio within 3 s, no network), that
 * sentence and the rest of the reply go to [offline], silently. Same session scheme as [SherpaTts].
 */
class CloudTts(
    private val offline: () -> TtsEngine,
    /** Streams [text]'s PCM to the callback (which returns false to abort); true only if the whole sentence arrived. */
    private val fetch: (text: String, onPcm: (ByteArray, Int) -> Boolean) -> Boolean,
) : TtsEngine {
    constructor(url: String, token: String, device: String, offline: () -> TtsEngine) :
        this(offline, { text, onPcm -> fetchPcm(url, token, device, text, TIMEOUT_MS, onPcm) })

    override val name get() = reply?.offline?.name ?: "ElevenLabs"

    private sealed interface Item {
        val session: Int
    }
    private class Audio(override val session: Int, val samples: ShortArray) : Item
    private class Fail(override val session: Int, val from: Int) : Item
    private class End(override val session: Int) : Item

    /** One reply. Main thread only. */
    private class Reply(val id: Int, val onStart: () -> Unit, val onWord: () -> Unit, val onLevel: (Float) -> Unit, val onEnd: (String?) -> Unit) {
        val texts = ArrayList<String>()
        var started = false
        var finished = false
        var offline: TtsEngine? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val synth = Executors.newSingleThreadExecutor { Thread(it, "sahu-cloud-tts") }
    private val queue = LinkedBlockingQueue<Item>()
    private val session = AtomicInteger()
    @Volatile private var failed = -1 // session whose cloud audio failed; nothing more is fetched for it
    @Volatile private var levels: ((Float) -> Unit)? = null
    @Volatile private var alive = true
    @Volatile private var paused = false
    @Volatile private var track: AudioTrack? = null
    private var reply: Reply? = null
    private val player = thread(start = false, name = "sahu-cloud-play") { playLoop() }

    override fun begin(onStart: () -> Unit, onWord: () -> Unit, onLevel: (Float) -> Unit, onEnd: (String?) -> Unit) {
        stop()
        reply = Reply(session.get(), onStart, onWord, onLevel, onEnd)
        levels = onLevel
        paused = false
    }

    override fun enqueue(text: String) {
        val r = reply ?: return
        r.texts += text
        r.offline?.let { return it.enqueue(text) }
        val index = r.texts.size - 1
        synth.execute { synthesize(text, index, r.id) }
    }

    override fun finish() {
        val r = reply ?: return
        r.finished = true
        r.offline?.let { return it.finish() }
        synth.execute { if (session.get() == r.id && failed != r.id) queue.put(End(r.id)) } // after every sentence before it
    }

    override fun stop() {
        session.incrementAndGet()
        reply?.offline?.stop()
        reply = null
        levels = null
        queue.clear()
        track?.let {
            it.pause()
            it.flush()
        }
    }

    override fun pause() {
        reply?.offline?.let { return it.pause() }
        paused = true
        track?.pause()
    }

    override fun resume() {
        reply?.offline?.let { return it.resume() }
        if (!paused) return
        paused = false
        track?.play()
    }

    override fun shutdown() {
        stop()
        alive = false
        player.interrupt()
        synth.shutdownNow()
    }

    private fun synthesize(text: String, index: Int, s: Int) {
        if (session.get() != s || failed == s) return
        val t0 = SystemClock.elapsedRealtime()
        var odd: Byte? = null // a sample split across two network reads
        val ok = try {
            fetch(text) { buf, n ->
                var i = 0
                val out = ShortArray((n + (if (odd != null) 1 else 0)) / 2)
                var k = 0
                odd?.let { lo ->
                    if (n > 0) {
                        out[k++] = ((buf[0].toInt() shl 8) or (lo.toInt() and 0xFF)).toShort()
                        i = 1
                        odd = null
                    }
                }
                while (i + 1 < n) {
                    out[k++] = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort()
                    i += 2
                }
                if (i < n) odd = buf[i]
                if (k > 0) queue.put(Audio(s, out))
                session.get() == s
            }
        } catch (e: Exception) {
            false
        }
        if (session.get() != s) return
        if (ok) {
            Log.i(TAG, "cloud voice: ${text.length} chars in ${SystemClock.elapsedRealtime() - t0} ms")
        } else {
            // If part of this sentence already played, the offline voice says it again from the start: no lost words.
            Log.i(TAG, "cloud voice unavailable; offline voice for the rest of this reply")
            failed = s
            queue.put(Fail(s, index))
        }
    }

    /** Main thread: hand the failed sentence and everything after it to the offline voice. */
    private fun switchOffline(s: Int, from: Int) {
        val r = reply?.takeIf { it.id == s && it.offline == null } ?: return
        val e = offline()
        r.offline = e
        e.begin({ started(r) }, r.onWord, r.onLevel) { err ->
            if (reply === r) {
                reply = null
                r.onEnd(err)
            }
        }
        r.texts.drop(from).forEach(e::enqueue)
        if (r.finished) e.finish()
    }

    private fun started(r: Reply) {
        if (r.started) return
        r.started = true
        r.onStart()
    }

    private fun playLoop() {
        try {
            while (alive) {
                val item = queue.take()
                try {
                    if (item.session != broken) playOne(item)
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "cloud voice playback failed", e)
                    broken = item.session
                    failed = item.session
                    main.post { switchOffline(item.session, 0) } // e.g. no AudioTrack: the whole reply offline
                }
            }
        } catch (_: InterruptedException) {
            // shutdown
        } finally {
            track?.release()
        }
    }

    private var current = -1
    private var playEnd = 0L // uptime when the audio written so far finishes playing (player thread only)
    private var startedSession = -1
    private var broken = -1 // session whose playback threw

    init {
        player.start() // after every field above is initialized
    }

    private fun playOne(item: Item) {
        val s = item.session
        if (s != session.get()) return
        if (s != current) {
            current = s
            playEnd = 0L
        }
        when (item) {
            is Audio -> {
                val t = track()
                if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
                if (startedSession != s) {
                    startedSession = s
                    main.post { reply?.takeIf { it.id == s }?.let(::started) }
                }
                var off = 0
                val block = 1024
                while (off < item.samples.size && s == session.get()) {
                    val n = minOf(block, item.samples.size - off)
                    var sum = 0.0
                    for (i in off until off + n) sum += item.samples[i].toDouble() * item.samples[i]
                    levels?.invoke(VoiceConfig.level(sqrt(sum / n) / 32768.0))
                    while (paused && s == session.get()) {
                        Thread.sleep(20)
                        playEnd += 20
                    }
                    var w = 0
                    while (w < n && s == session.get()) {
                        val r = t.write(item.samples, off + w, n - w, AudioTrack.WRITE_NON_BLOCKING)
                        if (r < 0) break
                        if (r == 0) Thread.sleep(5) else w += r
                    }
                    playEnd = max(playEnd, SystemClock.uptimeMillis()) + n * 1000L / SAMPLE_RATE
                    off += n
                }
            }
            is Fail, is End -> {
                track?.stop() // plays out whatever is still buffered
                while (s == session.get() && playEnd > 0 && (paused || SystemClock.uptimeMillis() < playEnd + 120)) {
                    Thread.sleep(20)
                    if (paused) playEnd += 20
                }
                if (s != session.get()) return
                levels?.invoke(0f)
                if (item is Fail) {
                    main.post { switchOffline(s, item.from) }
                } else {
                    main.post {
                        val r = reply?.takeIf { it.id == s } ?: return@post
                        reply = null
                        r.onEnd(null)
                    }
                }
            }
        }
    }

    private fun track(): AudioTrack = track ?: AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        )
        // ~100 ms: small, so the mouth level stays close to what's heard
        .setBufferSizeInBytes(max(AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), SAMPLE_RATE / 10 * 2))
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
        .also { track = it }

    companion object {
        private const val TAG = "SahuVoice"
        /** The Worker asks ElevenLabs for pcm_22050: 16-bit little-endian mono. */
        const val SAMPLE_RATE = 22_050
        /** Connect, and between reads: a slower cloud answer goes to the offline voice instead. */
        const val TIMEOUT_MS = 3_000

        /** Premium voice only when the user turned it on, this build has Sahu Cloud, and the phone is online. */
        fun useCloud(premiumVoice: Boolean, builtInUrl: String, online: Boolean) = premiumVoice && builtInUrl.isNotBlank() && online

        /** POST {"text"} to `<url>/tts`. Never logs the text. False on any HTTP error, timeout or network failure. */
        fun fetchPcm(url: String, token: String, device: String, text: String, timeoutMs: Int, onPcm: (ByteArray, Int) -> Boolean): Boolean {
            val conn = URL(url.trimEnd('/') + "/tts").openConnection() as HttpURLConnection
            return try {
                conn.requestMethod = "POST"
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("X-Sahu-Token", token)
                conn.setRequestProperty("X-Sahu-Device", device)
                conn.outputStream.use { it.write(JSONObject().put("text", text).toString().toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode != 200) {
                    Log.i(TAG, "cloud voice: HTTP ${conn.responseCode}")
                    return false
                }
                val buf = ByteArray(4096)
                conn.inputStream.use { input ->
                    var n = input.read(buf)
                    while (n >= 0) {
                        if (!onPcm(buf, n)) return false
                        n = input.read(buf)
                    }
                }
                true
            } catch (e: java.io.IOException) {
                Log.i(TAG, "cloud voice: ${e.javaClass.simpleName}")
                false
            } finally {
                conn.disconnect()
            }
        }
    }
}
