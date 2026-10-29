package ai.sahu.heysahu.voice

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Test
import kotlin.concurrent.thread

class AudioCaptureLeaseTest {
    @Test fun rapidStopStartCannotOverlapNativeCleanupAndNewCapture() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val second = CountDownLatch(1)
        val old = thread { AudioCaptureLease.withLease({ true }) { entered.countDown(); release.await(3, TimeUnit.SECONDS) } }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        val next = thread { AudioCaptureLease.withLease({ true }) { second.countDown() } }
        assertFalse(second.await(100, TimeUnit.MILLISECONDS))
        release.countDown(); assertTrue(second.await(2, TimeUnit.SECONDS)); old.join(2000); next.join(2000)
    }
    @Test fun stoppingAQueuedCaptureNeverAllocatesTheMicrophone() {
        val held = CountDownLatch(1); val release = CountDownLatch(1)
        val running = AtomicBoolean(true); val allocated = AtomicBoolean(false)
        val old = thread { AudioCaptureLease.withLease({ true }) { held.countDown(); release.await(3, TimeUnit.SECONDS) } }
        assertTrue(held.await(2, TimeUnit.SECONDS))
        val next = thread { AudioCaptureLease.withLease({ running.get() }) { allocated.set(true) } }
        running.set(false); next.join(1000)
        assertFalse(next.isAlive); assertFalse(allocated.get()); release.countDown(); old.join(2000)
    }
}
