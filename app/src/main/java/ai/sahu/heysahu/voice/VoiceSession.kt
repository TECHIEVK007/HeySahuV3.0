package ai.sahu.heysahu.voice

import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

interface VoiceSession {
    val isWaiting: Boolean
    var wakeEnabled: Boolean
    fun start()
    fun stop()
    fun talk(startConversation: Boolean = false)
    fun inject(text: String)
    fun answer(yes: Boolean)
}

/** The old worker must finish native cleanup before a new worker can touch the shared recognizer. */
object AudioCaptureLease {
    private val semaphore = Semaphore(1, true)
    fun <T> withLease(stillRunning: () -> Boolean, block: () -> T): T? {
        while (stillRunning()) {
            if (!semaphore.tryAcquire(100, TimeUnit.MILLISECONDS)) continue
            try { return if (stillRunning()) block() else null }
            finally { semaphore.release() }
        }
        return null
    }
}
