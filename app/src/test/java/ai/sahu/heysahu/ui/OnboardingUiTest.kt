package ai.sahu.heysahu.ui

import ai.sahu.heysahu.core.*
import ai.sahu.heysahu.memory.*
import android.Manifest
import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-320dpi")
class OnboardingUiTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val wakeRequests = mutableListOf<Boolean>()
    private val demo = WakeDemoController({ wakeRequests += it }, { SahuBus.wakeDemo.value = it })
    private var finished = 0
    private lateinit var owner: androidx.lifecycle.LifecycleOwner
    private lateinit var activityContext: android.content.Context
    @Before fun reset() {
        SahuPrefs.get(app).clear()
        // Robolectric does not run the merged manifest Startup provider automatically.
        try { androidx.work.WorkManager.getInstance(app) }
        catch (_: IllegalStateException) { androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build()) }
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        SahuBus.lastWake.value = null; SahuBus.state.value = SahuState.Idle; SahuBus.wakeReady.value = false; SahuBus.amplitude.value = 0f
        compose.mainClock.autoAdvance = false
    }
    private fun start(step: Int = 0, largeFont: Boolean = false) {
        OnboardingDraftStore(app).save(OnboardingDraft(step))
        compose.setContent { SahuTheme {
            owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            activityContext = androidx.compose.ui.platform.LocalContext.current
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, if (largeFont) 2f else 1f)) {
                OnboardingScreen(onDone = { finished++ }, demoController = demo)
            }
        } }
        frame()
    }
    private fun frame() { compose.mainClock.advanceTimeBy(400); compose.waitForIdle() }
    private fun click(text: String) { compose.onNodeWithText(text).performClick(); frame() }
    @Test fun allSixStepsBackNextAndFinishWithoutPermissionsOrConsent() {
        start()
        val titles = listOf("Hi, I'm Sahana — Sahu for short.", "What should I call you?", "Let me hear you", "My brain", "Try it: say “Hey Sahu”", "Keep me awake")
        for (i in 0..5) {
            compose.onNodeWithText("Step ${i+1} of 6").assertExists()
            compose.onNodeWithText(titles[i]).assertExists()
            if (i < 3) compose.onNodeWithText("Skip setup").assertDoesNotExist() else compose.onNodeWithText("Skip setup").assertExists()
            if (i > 0) { click("Back"); compose.onNodeWithText("Step $i of 6").assertExists(); click("Next") }
            if (i < 5) click("Next")
        }
        click("Finish")
        compose.runOnIdle { assertEquals(1, finished); assertTrue(SahuPrefs.get(app).state.value.onboardingDone); assertTrue(wakeRequests.isEmpty()) }
    }
    @Test fun nameConsentValidationAndBackNavigationPreserveInput() {
        start(1)
        click("Remember my name")
        compose.onNodeWithText("Next").assertIsNotEnabled()
        compose.onNodeWithText("Your name").performTextInput("Demo User"); frame()
        compose.onNodeWithText("Next").assertIsEnabled()
        click("Next"); click("Back")
        compose.onNodeWithText("Demo User").assertExists()
        click("Next"); click("Next"); click("Skip setup")
        compose.waitUntil(10_000) { compose.mainClock.advanceTimeByFrame(); finished == 1 }
        assertEquals("your name is Demo User", runBlocking { MemoryStore.get(app).search("Demo User") }.first().text)
        assertEquals(OnboardingDraft(), OnboardingDraftStore(app).load())
    }
    @Test fun skipWorksFromEachOptionalStepAndDoesNotStartMic() {
        start(3)
        click("Skip setup")
        compose.runOnIdle { assertEquals(1, finished); assertTrue(wakeRequests.isEmpty()) }
    }
    @Test fun wakeTestDisabledWhenMicDeniedAndMeterDoesNotShowStaleAudio() {
        SahuBus.amplitude.value = 0.9f
        start(4)
        compose.onNodeWithText("Start test").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Microphone level 0 percent").assertExists()
        compose.onNodeWithText("Keep listening for “Hey Sahu” after setup").assertIsNotEnabled()
        assertTrue(wakeRequests.isEmpty())
    }
    @Test fun wakeDetectionShowsOnlyAfterExplicitStartAndKeepOffStopsOnNavigation() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start(4)
        assertTrue(wakeRequests.isEmpty())
        click("Start test")
        compose.runOnIdle {
            SahuBus.wakeReady.value = true
            SahuBus.amplitude.value = 0.6f
            SahuBus.lastWake.value = ai.sahu.heysahu.wake.WakeDetection("HEY_SAHU", emptyList(), 0.25f, System.currentTimeMillis()+100)
        }
        frame()
        compose.onNodeWithText("Heard you! ✓ (hey sahu)").assertExists()
        compose.onNodeWithContentDescription("Microphone level 60 percent").assertExists()
        click("Next")
        assertEquals(listOf(true, false), wakeRequests)
        assertFalse(SahuBus.wakeDemo.value)
    }
    @Test fun largeFontNavigationStacksAndDoesNotOverlap() {
        start(2, largeFont = true)
        val back = compose.onNodeWithText("Back").fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithText("Next").fetchSemanticsNode().boundsInRoot
        assertTrue(back.bottom <= next.top)
        assertEquals(back.left, next.left, 1f)
        assertTrue(next.bottom <= 1600f)
    }
    @Test fun skipFromWakeStepStopsItsTemporaryMic() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start(4); click("Start test"); click("Skip setup")
        assertEquals(listOf(true, false), wakeRequests)
        assertEquals(1, finished)
    }
    @Test fun skipFromBatteryStepFinishesSetup() {
        start(5); click("Skip setup"); assertEquals(1, finished)
    }
    @Test fun keepListeningToggleIsOperationalWithoutStartingADemo() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start(4)
        click("Keep listening for “Hey Sahu” after setup")
        assertTrue(wakeRequests.isEmpty()); assertFalse(SahuBus.wakeDemo.value)
        click("Keep listening for “Hey Sahu” after setup")
        assertTrue(wakeRequests.isEmpty())
        click("Skip setup"); assertEquals(1, finished); assertTrue(wakeRequests.isEmpty())
    }
    @Test fun permissionBadgesRefreshWhenReturningFromSystemSettings() {
        start(2)
        compose.onNodeWithText("Microphone · not allowed").assertExists()
        compose.runOnIdle {
            shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(true)
            (owner.lifecycle as androidx.lifecycle.LifecycleRegistry).handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
            (owner.lifecycle as androidx.lifecycle.LifecycleRegistry).handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        frame()
        compose.waitUntil(10_000) { compose.mainClock.advanceTimeByFrame(); compose.onAllNodes(hasText("Microphone · allowed")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Microphone · allowed").assertExists()
        compose.onNodeWithText("Notifications · allowed").assertExists()
        compose.runOnIdle {
            shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
            shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(false)
            (owner.lifecycle as androidx.lifecycle.LifecycleRegistry).handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
            (owner.lifecycle as androidx.lifecycle.LifecycleRegistry).handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        frame()
        compose.onNodeWithText("Microphone · not allowed").assertExists()
        compose.onNodeWithText("Notifications · not allowed").assertExists()
    }
    @Test fun unavailableOfflineModelHasNoActionableDownload() {
        compose.setContent { SahuTheme { BrainSetupContent(OfflineSetup.UNAVAILABLE) } }
        frame()
        compose.onNodeWithText("Offline download unavailable").assertIsNotEnabled()
        compose.onNodeWithText("Offline Gemma is unavailable in this build.", substring = true).assertExists()
    }
    @Test fun draftSurvivesCompositionRestoration() {
        val restorer = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        restorer.setContent { SahuTheme { OnboardingScreen(onDone = {}, demoController = demo) } }
        frame(); click("Next")
        compose.onNodeWithText("Your name").performTextInput("Demo Name"); frame()
        click("Remember my name"); click("Next")
        restorer.emulateSavedInstanceStateRestore(); frame()
        compose.onNodeWithText("Step 3 of 6").assertExists()
        click("Back")
        compose.onNodeWithText("Demo Name").assertExists()
        compose.onNodeWithText("Remember my name").assertIsOn()
    }

    @Test @Config(qualifiers = "w320dp-h480dp-160dpi") fun compactScreenKeepsNavigationInsideWindow() {
        start(2, largeFont = true)
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val back = compose.onNodeWithText("Back").fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithText("Next").fetchSemanticsNode().boundsInRoot
        assertTrue(back.bottom <= next.top); assertTrue(next.bottom <= root.bottom)
        assertTrue(back.height >= 48); assertTrue(next.height >= 48)
    }
    @Test @Config(qualifiers = "w800dp-h360dp-land-160dpi") fun landscapeKeepsNavigationInsideWindow() {
        start(5)
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val back = compose.onNodeWithText("Back").fetchSemanticsNode().boundsInRoot
        val finish = compose.onNodeWithText("Finish").fetchSemanticsNode().boundsInRoot
        assertTrue(back.right <= finish.left)
        assertTrue(finish.bottom <= root.bottom)
    }

    @Test fun keptWakeConsentStartsOnlyAfterSetupFinishes() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start(4)
        click("Keep listening for “Hey Sahu” after setup")
        assertTrue(wakeRequests.isEmpty())
        click("Next"); assertTrue(wakeRequests.isEmpty())
        click("Finish"); assertEquals(1, finished)
        assertEquals(listOf(true), wakeRequests); assertFalse(SahuBus.wakeDemo.value)
    }
    @Test fun enteredNameIsNotRememberedWithoutConsent() {
        start(1)
        compose.onNodeWithText("Your name").performTextInput("Unconsented Unique Name"); frame()
        click("Next"); click("Next"); click("Skip setup")
        compose.waitUntil(10_000) { compose.mainClock.advanceTimeByFrame(); finished == 1 }
        assertTrue(runBlocking { MemoryStore.get(app).recent(100) }.none { it.text == "your name is Unconsented Unique Name" })
    }

    @Test fun skippingActiveDemoWithKeepConsentDoesNotQueueStopThenStart() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        start(4); click("Start test"); click("Keep listening for “Hey Sahu” after setup")
        click("Skip setup")
        assertEquals(1, finished); assertEquals(listOf(true), wakeRequests)
        assertFalse(SahuBus.wakeDemo.value)
    }

    @Test fun modelSetupExposesARealDownloadAndCloudConfigurationPath() {
        compose.setContent { SahuTheme { BrainSetupContent(OfflineSetup.DOWNLOADABLE) } }
        frame()
        compose.onNodeWithText("Download").assertIsEnabled()
        compose.onNodeWithText("Set up cloud provider").assertIsEnabled()
        compose.onNodeWithText("Offline download unavailable").assertDoesNotExist()
    }
    @Test fun cloudSettingsCanBeOpenedAndClosedWithoutLosingSetupProgress() {
        start(3)
        compose.onNodeWithText("Set up cloud provider").performScrollTo().performClick(); frame()
        compose.onNodeWithText("Settings").assertExists()
        compose.onNodeWithContentDescription("Back").performClick(); frame()
        compose.onNodeWithText("Step 4 of 6").assertExists()
        click("Skip setup"); assertEquals(1, finished)
    }

}
