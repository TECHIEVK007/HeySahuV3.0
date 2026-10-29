package ai.sahu.heysahu.core

import org.junit.Assert.*
import org.junit.Test

class OnboardingLogicTest {
    @Test fun allSixStepsHaveBoundedBackNextAndSkip() {
        var d = OnboardingDraft()
        assertEquals(0, d.back().step)
        for (i in 0..5) { assertEquals(i, d.step); assertEquals(i >= 3, d.canSkip); d = d.next() }
        assertEquals(5, d.step)
        for (i in 5 downTo 0) { assertEquals(i, d.step); d = d.back() }
    }
    @Test fun optionalNameRequiresConsentAndValidInput() {
        assertNull(OnboardingDraft().nameError)
        assertNotNull(OnboardingDraft(rememberName = true).nameError)
        assertNotNull(OnboardingDraft(name = "  ", rememberName = true).nameError)
        assertNotNull(OnboardingDraft(name = "123!!").nameError)
        assertNotNull(OnboardingDraft(name = "A".repeat(61)).nameError)
        assertNotNull(OnboardingDraft(name = "A\nB").nameError)
        listOf("Vamsi Krishna", "సాహు", "李明", "O’Connor", "Ana-María").forEach { assertNull(OnboardingDraft(name = it, rememberName = true).nameError) }
    }
    @Test fun offlineStateNeverOffersAnUnconfiguredDownload() {
        assertEquals(OfflineSetup.UNAVAILABLE, offlineSetup(BrainTier.FULL_LOCAL, false, false))
        assertEquals(OfflineSetup.DOWNLOADABLE, offlineSetup(BrainTier.FULL_LOCAL, false, true))
        assertEquals(OfflineSetup.INSTALLED, offlineSetup(BrainTier.FULL_LOCAL, true, false))
        assertEquals(OfflineSetup.UNSUPPORTED, offlineSetup(BrainTier.HYBRID, false, true))
    }
    @Test fun micMeterIsZeroWhenStoppedAndClampsRealInput() {
        assertEquals(0f, demoMicLevel(false, 0.8f))
        assertEquals(0f, demoMicLevel(true, Float.NaN))
        assertEquals(0f, demoMicLevel(true, -1f))
        assertEquals(1f, demoMicLevel(true, 2f))
        assertEquals(0.4f, demoMicLevel(true, 0.4f))
    }
    @Test fun wakeRequiresExplicitTestConsentAndStopsOnExitOrBackground() {
        val events = mutableListOf<Boolean>(); var demo = false
        val c = WakeDemoController({ events += it }, { demo = it })
        c.configure(true, true, false); c.foreground(true)
        assertTrue(events.isEmpty())
        c.test(true); assertEquals(listOf(true), events); assertTrue(demo)
        c.foreground(false); assertEquals(listOf(true, false), events); assertFalse(demo)
        c.foreground(true); assertEquals(listOf(true, false, true), events)
        c.configure(true, false, false); assertFalse(c.testing); assertFalse(demo)
        assertEquals(listOf(true, false, true, false), events)
    }
    @Test fun keepConsentWorksWithoutATestAndCanBeRevoked() {
        val events = mutableListOf<Boolean>(); var demo = false
        val c = WakeDemoController({ events += it }, { demo = it })
        c.foreground(true); c.configure(true, true, true)
        assertTrue(events.isEmpty()); c.complete()
        assertEquals(listOf(true), events); assertFalse(demo)
        c.configure(true, false, true); c.foreground(false)
        assertEquals(listOf(true), events)
        c.configure(true, false, false)
        assertEquals(listOf(true, false), events)
    }
    @Test fun revokingKeepDuringTestOnlyKeepsForegroundTest() {
        val events = mutableListOf<Boolean>()
        val c = WakeDemoController({ events += it }, {})
        c.foreground(true); c.configure(true, true, true); c.test(true)
        c.configure(true, true, false); assertEquals(listOf(true), events)
        c.foreground(false); assertEquals(listOf(true, false), events)
    }
    @Test fun revokingMicAlwaysStopsAndPermissionAloneNeverStartsTest() {
        val events = mutableListOf<Boolean>()
        val c = WakeDemoController({ events += it }, {})
        c.foreground(true); c.configure(false, true, false); c.test(true)
        assertTrue(events.isEmpty()); assertFalse(c.testing)
        c.configure(true, true, false); assertTrue(events.isEmpty())
        c.test(true); c.configure(false, true, true)
        assertEquals(listOf(true, false), events); assertFalse(c.testing)
    }
    @Test fun startFailuresAreVisibleAndDoNotLoopOrClaimListening() {
        var attempts = 0; var demo = false
        val c = WakeDemoController({ if (it) { attempts++; throw IllegalStateException() } }, { demo = it })
        c.foreground(true); c.configure(true, true, false); c.test(true)
        assertNotNull(c.error); assertFalse(c.testing); assertFalse(demo)
        c.configure(true, true, false); assertEquals(1, attempts)
        c.test(true); assertEquals(2, attempts)
    }
    @Test fun keepConsentCannotStartAForegroundServiceFromBackground() {
        val events = mutableListOf<Boolean>()
        val c = WakeDemoController({ events += it }, {})
        c.configure(true, true, true); c.complete(); assertTrue(events.isEmpty())
        c.foreground(true); assertEquals(listOf(true), events)
        c.dispose(); assertEquals(listOf(true), events)
    }
    @Test fun finishingWithKeepDoesNotStopAndRestartAnActiveMicrophone() {
        val events = mutableListOf<Boolean>(); var demo = false
        val c = WakeDemoController({ events += it }, { demo = it })
        c.foreground(true); c.configure(true, true, true); c.test(true)
        assertEquals(listOf(true), events); assertTrue(demo)
        c.complete(); c.dispose()
        assertEquals(listOf(true), events); assertFalse(demo)
    }

    @Test fun stopDispatchFailureCannotEscapeLeavingStepFive() {
        var demo = false
        val c = WakeDemoController({ if (!it) throw SecurityException("synthetic Android background restriction") }, { demo = it })
        c.foreground(true); c.configure(true, true, false); c.test(true)
        c.configure(true, false, false); c.dispose()
        assertFalse(demo); assertFalse(c.testing); assertNotNull(c.error)
    }

}
