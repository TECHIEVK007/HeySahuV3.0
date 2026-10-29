package ai.sahu.heysahu.core

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CrashJournalTest {
    @Test fun evidenceContainsStackButNotSensitiveExceptionMessages() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        CrashJournal.install(app)
        CrashJournal.mark("onboarding step=5")
        CrashJournal.record("worker failure", IllegalStateException("synthetic-private-utterance"))
        val evidence = CrashJournal.read(app)
        assertTrue(evidence.contains("onboarding step=5")); assertTrue(evidence.contains("IllegalStateException"))
        assertFalse(evidence.contains("synthetic-private-utterance"))
    }
    @Test fun cancellationIsNotConvertedIntoAListeningError() {
        var shown = false
        try { recoverOperation("test", { shown = true }) { throw CancellationException() }; fail("swallowed cancellation") }
        catch (_: CancellationException) { }
        assertFalse(shown)
    }
    @Test fun fatalVmFailuresAreNotPretendedToRecover() {
        var shown = false
        try { recoverOperation("test", { shown = true }) { throw OutOfMemoryError("synthetic") }; fail("swallowed VM failure") }
        catch (_: OutOfMemoryError) { }
        assertFalse(shown)
    }
}
