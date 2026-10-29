package ai.sahu.heysahu.brain

import ai.sahu.heysahu.core.*
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SkippedSetupTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    @Before fun setup() {
        CloudSettings::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        CloudSettings.get(app).clear()
        SahuBus.chatSetupRequired.value = false
    }
    @Test fun skippingModelSetupNeverReturnsARepeatedSpokenCloudError() = runBlocking {
        val router = BrainRouter(app, BrainTier.HYBRID, null)
        repeat(3) {
            try { router.reply(emptyList(), "hello"); fail("Missing setup must not become spoken model output") }
            catch (e: BrainException) { assertTrue(e.setupRequired); assertFalse(e.userMessage.contains("My cloud brain")) }
        }
        assertTrue(SahuBus.chatSetupRequired.value)
    }
    @Test fun onDeviceModeDoesNotPretendACloudKeyMakesLocalInferenceReady() {
        assertFalse(chatConfigured(BrainMode.ON_DEVICE, false, true))
        assertTrue(chatConfigured(BrainMode.AUTO, false, true))
        assertFalse(chatConfigured(BrainMode.AUTO, false, false))
        assertTrue(chatConfigured(BrainMode.ON_DEVICE, true, false))
    }
    @Test fun offlineAndUnconfiguredDecisionsRemainExplicit() {
        assertTrue(BrainRouter.decide(BrainTier.HYBRID, BrainMode.AUTO, null, emptyList(), false, false) is BrainRouter.Decision.Unavailable)
        val d = BrainRouter.decide(BrainTier.HYBRID, BrainMode.AUTO, CloudProvider.OPENROUTER, listOf(CloudProvider.OPENROUTER), false, false)
        assertEquals(BrainRouter.Decision.Unavailable(BrainRouter.OFFLINE_SPEECH), d)
        assertEquals(BrainRouter.Decision.Local, BrainRouter.decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, null, emptyList(), false, true))
    }
    @Test fun incompleteCloudSetupCannotMasqueradeAsConfigured() {
        val settings = CloudSettings.get(app)
        settings.setOpenRouterModel("example/model:free")
        assertNull(settings.config(CloudProvider.OPENROUTER))
        settings.setSahuUrl("https://example.com/v1"); settings.setSahuModel("model")
        assertNull(settings.config(CloudProvider.SAHU_CLOUD))
    }
}
