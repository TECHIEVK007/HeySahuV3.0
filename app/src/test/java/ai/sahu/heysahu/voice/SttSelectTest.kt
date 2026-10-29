package ai.sahu.heysahu.voice

import ai.sahu.heysahu.core.SpeechEngine
import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SttSelectTest {
    private fun pick(choice: SpeechEngine = SpeechEngine.AUTO, onDevice: Boolean = false, online: Boolean = false, allowOnline: Boolean = false, missing: Boolean = false) =
        SttSelect.pick(choice, onDevice, online, allowOnline, missing)

    @Test fun onDeviceWinsWhenAvailable() {
        assertEquals(SttKind.ON_DEVICE, pick(onDevice = true, online = true))
        assertEquals(SttKind.ON_DEVICE, pick(SpeechEngine.ANDROID, onDevice = true))
    }

    @Test fun onlineOnlyWithOptIn() {
        assertEquals(SttKind.SHERPA, pick(online = true))
        assertEquals(SttKind.ONLINE, pick(online = true, allowOnline = true))
        assertEquals(SttKind.SHERPA, pick(allowOnline = true)) // nothing installed
    }

    @Test fun sherpaChoiceAlwaysSherpa() {
        assertEquals(SttKind.SHERPA, pick(SpeechEngine.SHERPA, onDevice = true, online = true, allowOnline = true))
    }

    @Test fun missingLanguageFallsBackOnlyInAuto() {
        assertEquals(SttKind.SHERPA, pick(onDevice = true, missing = true))
        assertEquals(SttKind.ON_DEVICE, pick(SpeechEngine.ANDROID, onDevice = true, missing = true))
    }

    @Test fun errorsMapToPillMessages() {
        assertEquals(AsrStep.NoSpeech, SttSelect.forError(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals(AsrStep.NoSpeech, SttSelect.forError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals("No connection for speech", (SttSelect.forError(SpeechRecognizer.ERROR_NETWORK) as AsrStep.Failed).notice)
        assertEquals("No connection for speech", (SttSelect.forError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT) as AsrStep.Failed).notice)
        assertEquals("Mic is busy", (SttSelect.forError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY) as AsrStep.Failed).notice)
        assertEquals("Microphone permission needed", (SttSelect.forError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) as AsrStep.Failed).notice)
        for (code in listOf(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) {
            assertTrue((SttSelect.forError(code) as AsrStep.Failed).languageMissing)
        }
        assertEquals("Speech recognition failed", (SttSelect.forError(999) as AsrStep.Failed).notice)
    }

    @Test fun rmsLevelIsClamped() {
        assertEquals(0f, SttSelect.level(-10f), 0f)
        assertEquals(1f, SttSelect.level(20f), 0f)
        assertEquals(0.5f, SttSelect.level(4f), 1e-4f)
    }
}
