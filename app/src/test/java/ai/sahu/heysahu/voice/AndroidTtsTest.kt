package ai.sahu.heysahu.voice

import android.app.Application
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTextToSpeech

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidTtsTest {
    private val ended = mutableListOf<String?>()

    private fun startReplyBeforeInit(): AndroidTts {
        ShadowTextToSpeech.addLanguageAvailability(java.util.Locale.US)
        val tts = AndroidTts(ApplicationProvider.getApplicationContext<Application>())
        tts.begin({}, {}, {}, { ended += it })
        tts.enqueue("Your calendar is clear.") // the engine hasn't called onInit yet
        tts.finish()
        ShadowLooper.idleMainLooper()
        return tts
    }

    @Test fun firstReplyWaitsForTheEngineInsteadOfFailing() {
        startReplyBeforeInit()
        assertEquals(emptyList<String?>(), ended)
        val shadow = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        shadow.onInitListener.onInit(TextToSpeech.SUCCESS)
        ShadowLooper.idleMainLooper()
        assertEquals("Your calendar is clear.", shadow.lastSpokenText)
        assertEquals(listOf<String?>(null), ended) // finished normally, no "Voice still starting"
    }

    @Test fun engineThatNeverStartsEndsTheReplyWithANotice() {
        startReplyBeforeInit()
        ShadowLooper.idleMainLooper(6, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(listOf<String?>("Voice still starting"), ended)
        assertNull(shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).lastSpokenText)
    }
}
