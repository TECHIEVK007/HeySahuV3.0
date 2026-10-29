package ai.sahu.heysahu.brain

import ai.sahu.heysahu.brain.BrainRouter.Decision
import ai.sahu.heysahu.core.BrainTier
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class BrainRouterTest {
    @Test fun missingLocalModelUsesConfiguredCloudInAuto() {
        assertEquals(BrainRouter.Decision.Cloud(CloudProvider.OPENROUTER, false),
            BrainRouter.decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, null,
                listOf(CloudProvider.OPENROUTER), true, localInstalled = false))
    }
    @Test fun missingLocalModelWithoutCloudOffersSetup() {
        val d = BrainRouter.decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, null, emptyList(), true, false)
        assertTrue(d is BrainRouter.Decision.Unavailable)
    }
    @Test fun missingModelNeverBecomesOfflineFallback() {
        assertTrue(BrainRouter.decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, CloudProvider.OPENROUTER,
            listOf(CloudProvider.OPENROUTER), false, false) is BrainRouter.Decision.Unavailable)
    }
    @Test fun explicitOnDeviceMissingModelExplainsInstallation() {
        val d = BrainRouter.decide(BrainTier.FULL_LOCAL, BrainMode.ON_DEVICE, null, emptyList(), true, false)
        assertTrue((d as BrainRouter.Decision.Unavailable).speech.contains("Install"))
    }

    private val OR = CloudProvider.OPENROUTER
    private val SAHU = CloudProvider.SAHU_CLOUD
    private val both = listOf(OR, SAHU)

    private fun decide(tier: BrainTier, mode: BrainMode, default: CloudProvider?, configured: List<CloudProvider> = both, online: Boolean = true) =
        BrainRouter.decide(tier, mode, default, configured, online)

    @Test fun fullLocalOnDeviceIsAlwaysGemma() {
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.ON_DEVICE, OR))
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.ON_DEVICE, SAHU, online = true))
    }

    @Test fun fullLocalAutoUsesCloudOnlyWithAPickedDefaultAndValidatedNetwork() {
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, null)) // nothing picked
        assertEquals(Decision.Cloud(SAHU, fallbackToLocal = true), decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, SAHU))
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, SAHU, online = false))
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.AUTO, SAHU, configured = listOf(OR))) // picked but not set up
    }

    @Test fun fullLocalCloudOnlyStillFallsBackToGemma() {
        assertEquals(Decision.Cloud(OR, fallbackToLocal = true), decide(BrainTier.FULL_LOCAL, BrainMode.CLOUD_ONLY, null, configured = listOf(OR)))
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.CLOUD_ONLY, OR, online = false))
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.CLOUD_ONLY, null, configured = emptyList()))
    }

    @Test fun smallerPhonesUseCloudWhenOnlineElseSaySo() {
        for (tier in listOf(BrainTier.HYBRID, BrainTier.COMMAND_ONLY)) {
            assertEquals(Decision.Cloud(SAHU, fallbackToLocal = false), decide(tier, BrainMode.AUTO, SAHU))
            assertEquals(Decision.Cloud(OR, fallbackToLocal = false), decide(tier, BrainMode.CLOUD_ONLY, null, configured = listOf(OR)))
            assertEquals(Decision.Unavailable(BrainRouter.OFFLINE_SPEECH), decide(tier, BrainMode.AUTO, SAHU, online = false))
            assertEquals(Decision.Unavailable(BrainRouter.NOT_SET_UP_SPEECH), decide(tier, BrainMode.AUTO, null, configured = emptyList()))
            assertEquals(Decision.Unavailable(BrainRouter.NO_LOCAL_SPEECH), decide(tier, BrainMode.ON_DEVICE, SAHU))
        }
    }

    private val local = flowOf<BrainOut>(BrainOut.Text("local"))

    @Test fun cloudFailureBeforeFirstTokenFallsBack() = runBlocking {
        var fellBack = false
        val failing = flow<BrainOut> { throw IOException("timeout") }
        val out = BrainRouter.withFallback(failing, { local }) { fellBack = true }.toList()
        assertEquals(listOf(BrainOut.Text(BrainRouter.CLOUD_FALLBACK_SPEECH + " "), BrainOut.Text("local")), out)
        assertTrue(fellBack)
    }

    @Test fun emptyCloudReplyIsAFailureNeverSilence() = runBlocking {
        var fellBack = false
        val out = BrainRouter.withFallback(flowOf(), { local }) { fellBack = true }.toList()
        assertEquals(listOf(BrainOut.Text(BrainRouter.CLOUD_FALLBACK_SPEECH + " "), BrainOut.Text("local")), out)
        assertTrue(fellBack)
        // No Gemma: an error the pipeline shows, not an empty spoken reply.
        try {
            BrainRouter.withFallback(flowOf(), null) { fail() }.toList()
            fail("expected an error")
        } catch (e: BrainException) {
            assertEquals("My cloud brain didn't answer", e.userMessage)
        }
    }

    @Test fun cloudFailureMidReplyIsNotRetried() = runBlocking {
        val partial = flow<BrainOut> {
            emit(BrainOut.Text("Hel"))
            throw IOException("connection reset")
        }
        val got = mutableListOf<BrainOut>()
        try {
            BrainRouter.withFallback(partial, { local }) { fail("must not fall back after output started") }.collect { got += it }
            fail("expected an error")
        } catch (e: BrainException) {
            assertEquals(listOf(BrainOut.Text("Hel")), got)
        }
    }

    @Test fun noFallbackOnPhonesWithoutGemma() = runBlocking {
        try {
            BrainRouter.withFallback(flow { throw IOException("down") }, null) { fail() }.toList()
            fail("expected an error")
        } catch (e: BrainException) {
            assertEquals("Cloud brain failed", e.userMessage)
        }
    }

    @Test fun cloudSuccessPassesThrough() = runBlocking {
        val ok = flowOf<BrainOut>(BrainOut.Text("Hi"), BrainOut.Text(" there"))
        assertEquals(2, BrainRouter.withFallback(ok, { local }) { fail() }.toList().size)
    }

    @Test fun onlyFreeOpenRouterModels() {
        assertTrue(CloudProvider.isFreeOpenRouterModel("meta-llama/llama-3.3-8b-instruct:free"))
        assertFalse(CloudProvider.isFreeOpenRouterModel("openrouter/auto"))
        assertFalse(CloudProvider.isFreeOpenRouterModel("openai/gpt-4o"))
        assertFalse(CloudProvider.isFreeOpenRouterModel("some model:free"))
        assertFalse(CloudProvider.isFreeOpenRouterModel(""))
    }

    @Test fun sahuCloudUrls() {
        assertTrue(CloudProvider.isValidBaseUrl("https://sahu.example.com/v1"))
        assertTrue(CloudProvider.isValidBaseUrl("http://10.0.2.2:8080/v1")) // emulator → dev machine
        assertFalse(CloudProvider.isValidBaseUrl("http://sahu.example.com/v1")) // cleartext to the internet
        assertFalse(CloudProvider.isValidBaseUrl("ftp://x"))
    }

    @Test fun builtInSahuCloudUsesInstallIdAndServerModel() {
        val builtIn = "https://sahu-cloud.example.workers.dev/v1/"
        val c = CloudProvider.sahuCloudConfig("", "", null, builtIn, "install-1")!!
        assertEquals("https://sahu-cloud.example.workers.dev/v1", c.baseUrl)
        assertEquals(CloudProvider.BUILT_IN_SAHU_MODEL, c.model)
        assertEquals("install-1", c.apiKey)
        // A saved token wins over the install ID.
        assertEquals("tok", CloudProvider.sahuCloudConfig("", "", "tok", builtIn, "install-1")!!.apiKey)
    }

    @Test fun ownSahuServerNeedsItsOwnTokenAndModel() {
        val builtIn = "https://sahu-cloud.example.workers.dev/v1"
        assertEquals(null, CloudProvider.sahuCloudConfig("https://mine.example/v1", "m", null, builtIn, "install-1")) // install ID never leaks
        assertEquals(null, CloudProvider.sahuCloudConfig("https://mine.example/v1", "", "t", builtIn, "install-1"))
        assertEquals("m", CloudProvider.sahuCloudConfig("https://mine.example/v1", "m", "t", builtIn, "install-1")!!.model)
        assertEquals(null, CloudProvider.sahuCloudConfig("", "", null, "", "install-1")) // no built-in server in this build
    }

    @Test fun defaultBrainModeDependsOnTier() {
        assertEquals(BrainMode.ON_DEVICE, BrainMode.default(BrainTier.FULL_LOCAL))
        assertEquals(BrainMode.AUTO, BrainMode.default(BrainTier.HYBRID))
        assertEquals(BrainMode.AUTO, BrainMode.default(BrainTier.COMMAND_ONLY))
        // FULL_LOCAL on device with Sahu Cloud picked still stays local; HYBRID with it goes to the cloud.
        assertEquals(Decision.Local, decide(BrainTier.FULL_LOCAL, BrainMode.default(BrainTier.FULL_LOCAL), SAHU))
        assertEquals(Decision.Cloud(SAHU, fallbackToLocal = false), decide(BrainTier.HYBRID, BrainMode.default(BrainTier.HYBRID), SAHU))
    }

    @Test fun sahuCloudIsTheDefaultOnlyUntilTheUserChooses() {
        assertEquals(SAHU, CloudProvider.defaultCloud(null, hasBuiltIn = true))
        assertEquals(null, CloudProvider.defaultCloud(null, hasBuiltIn = false))
        assertEquals(null, CloudProvider.defaultCloud("NONE", hasBuiltIn = true))
        assertEquals(OR, CloudProvider.defaultCloud("OPENROUTER", hasBuiltIn = true))
    }
}
