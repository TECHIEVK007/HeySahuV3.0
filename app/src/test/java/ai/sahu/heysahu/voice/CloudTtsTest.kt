package ai.sahu.heysahu.voice

import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CloudTtsTest {
    private var server: HttpServer? = null

    @After fun close() = server?.stop(0) ?: Unit

    /** A local Sahu Cloud /v1/tts that answers with [status] (and PCM on 200) after [delayMs]. */
    private fun serve(status: Int, delayMs: Long = 0, pcm: ByteArray = ByteArray(0)): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/v1/tts") { ex ->
            ex.requestBody.readBytes()
            Thread.sleep(delayMs)
            ex.sendResponseHeaders(status, if (status == 200) pcm.size.toLong() else -1)
            if (status == 200) ex.responseBody.write(pcm)
            ex.close()
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}/v1"
    }

    private fun fetch(url: String, timeoutMs: Int = 500): Pair<Boolean, Int> {
        var bytes = 0
        val ok = CloudTts.fetchPcm(url, "t", "d", "Hello there.", timeoutMs) { _, n -> bytes += n; true }
        return ok to bytes
    }

    @Test fun fetchStreamsPcmOn200() = assertEquals(true to 6, fetch(serve(200, pcm = ByteArray(6))))

    @Test fun fetchFailsOn429() = assertEquals(false to 0, fetch(serve(429)))

    @Test fun fetchFailsFastOnTimeout() {
        val url = serve(200, delayMs = 2_000, pcm = ByteArray(4))
        val t0 = System.nanoTime()
        assertEquals(false to 0, fetch(url, timeoutMs = 300))
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 1_500)
    }

    @Test fun fetchFailsWhenUnreachable() {
        val port = ServerSocket(0).use { it.localPort } // closed again: nothing listens
        assertEquals(false to 0, fetch("http://127.0.0.1:$port/v1"))
    }

    @Test fun offlineOrSwitchedOffMeansOfflineVoice() {
        assertTrue(CloudTts.useCloud(premiumVoice = true, builtInUrl = "https://x/v1", online = true))
        assertFalse(CloudTts.useCloud(premiumVoice = true, builtInUrl = "https://x/v1", online = false))
        assertFalse(CloudTts.useCloud(premiumVoice = false, builtInUrl = "https://x/v1", online = true))
        assertFalse(CloudTts.useCloud(premiumVoice = true, builtInUrl = "", online = true))
    }

    private class FakeOffline : TtsEngine {
        override val name = "offline"
        val spoken = mutableListOf<String>()
        var finished = false
        private var onStart: () -> Unit = {}
        private var onEnd: (String?) -> Unit = {}
        override fun begin(onStart: () -> Unit, onWord: () -> Unit, onLevel: (Float) -> Unit, onEnd: (String?) -> Unit) {
            this.onStart = onStart
            this.onEnd = onEnd
        }
        override fun enqueue(text: String) { spoken += text; onStart() }
        override fun finish() { finished = true; onEnd(null) }
        override fun stop() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun shutdown() = Unit
    }

    /** Speaks [sentences] with a cloud that fails from sentence [failAt]; returns the offline engine and the callbacks seen. */
    private fun reply(failAt: Int, vararg sentences: String): Triple<FakeOffline, Int, List<String?>> {
        val offline = FakeOffline()
        var n = 0
        val tts = CloudTts({ offline }) { _, _ -> n++ < failAt } // success with no audio, then 429/timeout/offline
        var starts = 0
        val ends = mutableListOf<String?>()
        tts.begin({ starts++ }, {}, {}) { ends += it }
        sentences.forEach(tts::enqueue)
        tts.finish()
        val deadline = System.currentTimeMillis() + 3_000
        while (ends.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        tts.shutdown()
        return Triple(offline, starts, ends)
    }

    @Test fun firstSentenceFailsWholeReplyOffline() {
        val (offline, starts, ends) = reply(0, "One.", "Two.")
        assertEquals(listOf("One.", "Two."), offline.spoken)
        assertTrue(offline.finished)
        assertEquals(1, starts)
        assertEquals(listOf(null), ends) // silent: no error reaches the pipeline
    }

    @Test fun laterSentenceFailsRestOfReplyOffline() {
        val (offline, _, ends) = reply(1, "One.", "Two.", "Three.")
        assertEquals(listOf("Two.", "Three."), offline.spoken)
        assertEquals(listOf(null), ends)
    }

    @Test fun cloudOkNeverTouchesOffline() {
        val (offline, _, ends) = reply(99, "One.")
        assertEquals(emptyList<String>(), offline.spoken)
        assertEquals(listOf(null), ends)
    }

    @Test fun picksAnInstalledIndianFemaleVoice() {
        fun v(name: String, locale: Locale = Locale.forLanguageTag("en-IN"), network: Boolean = false, features: Set<String> = emptySet()) =
            Voice(name, locale, Voice.QUALITY_HIGH, Voice.LATENCY_NORMAL, network, features)
        val male = v("en-in-x-end-local")
        val notInstalled = v("en-in-x-ena-local", features = setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
        val online = v("en-in-x-ahp-network", network = true)
        val us = v("en-us-x-sfg-local", Locale.US)
        assertNull(AndroidTts.indianFemale(listOf(male, notInstalled, online, us)))
        val female = v("en-in-x-cxx-local")
        assertEquals(female, AndroidTts.indianFemale(listOf(male, female, us)))
    }
}
