package ai.sahu.heysahu.voice

import ai.sahu.heysahu.core.BrainTier
import ai.sahu.heysahu.voice.VoiceConfig.TtsModel.KOKORO
import ai.sahu.heysahu.voice.VoiceConfig.TtsModel.PIPER_AMY
import org.junit.Assert.assertEquals
import org.junit.Test

class TtsRouterTest {
    @Test fun lightVoiceForCommandOnlyPhones() {
        val both = { _: VoiceConfig.TtsModel -> true }
        assertEquals(KOKORO, TtsRouter.pickModel(BrainTier.FULL_LOCAL, installed = both))
        assertEquals(KOKORO, TtsRouter.pickModel(BrainTier.HYBRID, installed = both))
        assertEquals(PIPER_AMY, TtsRouter.pickModel(BrainTier.COMMAND_ONLY, installed = both))
    }

    @Test fun fallsBackToWhateverIsInstalled() {
        assertEquals(KOKORO, TtsRouter.pickModel(BrainTier.COMMAND_ONLY) { it == KOKORO })
        assertEquals(PIPER_AMY, TtsRouter.pickModel(BrainTier.FULL_LOCAL) { it == PIPER_AMY })
        assertEquals(null, TtsRouter.pickModel(BrainTier.FULL_LOCAL) { false })
    }

    @Test fun defaultKokoroVoiceExists() {
        assertEquals(3, VoiceConfig.KOKORO_VOICES.indexOf(VoiceConfig.KOKORO_VOICE)) // af_heart, per model metadata
        assertEquals(54, VoiceConfig.KOKORO_VOICES.size)
    }
}
