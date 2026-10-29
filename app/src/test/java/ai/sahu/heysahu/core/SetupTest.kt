package ai.sahu.heysahu.core

import ai.sahu.heysahu.core.BatteryHelper.Oem
import ai.sahu.heysahu.memory.ConversationTurn
import ai.sahu.heysahu.memory.FactSource
import ai.sahu.heysahu.memory.MemoryExport
import ai.sahu.heysahu.memory.MemoryFact
import ai.sahu.heysahu.voice.TtsRouter
import ai.sahu.heysahu.voice.VoiceConfig.TtsModel.KOKORO
import ai.sahu.heysahu.voice.VoiceConfig.TtsModel.PIPER_AMY
import ai.sahu.heysahu.wake.WakeConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupTest {
    @Test fun wakeSensitivityMapsToThreshold() {
        assertEquals(0.25f, WakeSensitivity.threshold(0.5f), 1e-6f) // default = sherpa-onnx default
        assertEquals(WakeSensitivity.STRICT_THRESHOLD, WakeSensitivity.threshold(0f), 1e-6f)
        assertEquals(WakeSensitivity.EAGER_THRESHOLD, WakeSensitivity.threshold(1f), 1e-6f)
        assertEquals(WakeSensitivity.EAGER_THRESHOLD, WakeSensitivity.threshold(7f), 1e-6f) // clamped
        assertTrue(WakeSensitivity.threshold(0.8f) < WakeSensitivity.threshold(0.2f)) // more eager = lower threshold
        val kw = WakeConfig.keywordsWithTuning("▁HE Y ▁SA H U @HEY_SAHU\n▁SA HA N A @SAHANA", thresholdOverride = 0.31f)
        assertEquals(2, Regex("#0.31").findAll(kw).count())
    }

    @Test fun voicePreferenceWithFallbacks() {
        val both = { _: ai.sahu.heysahu.voice.VoiceConfig.TtsModel -> true }
        assertEquals(PIPER_AMY, TtsRouter.pickModel(BrainTier.FULL_LOCAL, VoiceEngine.PIPER, both))
        assertEquals(KOKORO, TtsRouter.pickModel(BrainTier.COMMAND_ONLY, VoiceEngine.KOKORO, both))
        assertNull(TtsRouter.pickModel(BrainTier.FULL_LOCAL, VoiceEngine.SYSTEM, both))
        assertEquals(KOKORO, TtsRouter.pickModel(BrainTier.FULL_LOCAL, VoiceEngine.PIPER) { it == KOKORO }) // chosen one missing
    }

    @Test fun batteryHelperKnowsTheBigOems() {
        assertEquals(Oem.XIAOMI, BatteryHelper.oemFor("Xiaomi", "Redmi"))
        assertEquals(Oem.XIAOMI, BatteryHelper.oemFor("Xiaomi", "POCO"))
        assertEquals(Oem.OPPO_ONEPLUS_REALME, BatteryHelper.oemFor("OnePlus"))
        assertEquals(Oem.OPPO_ONEPLUS_REALME, BatteryHelper.oemFor("realme"))
        assertEquals(Oem.OPPO_ONEPLUS_REALME, BatteryHelper.oemFor("OPPO"))
        assertEquals(Oem.VIVO, BatteryHelper.oemFor("vivo", "iQOO"))
        assertEquals(Oem.SAMSUNG, BatteryHelper.oemFor("samsung"))
        assertEquals(Oem.HUAWEI, BatteryHelper.oemFor("HONOR"))
        assertEquals(Oem.OTHER, BatteryHelper.oemFor("Google", "google"))
        Oem.entries.forEach { assertTrue(BatteryHelper.steps(it).isNotEmpty()) }
    }

    @Test fun exportIsPlainJson() {
        val json = JSONObject(
            MemoryExport.toJson(
                listOf(MemoryFact(1, "your name is vamsi", 0L, FactSource.USER_ASKED)),
                listOf(ConversationTurn(1, "hi", "hello!", 1_000L)),
                exportedAt = 2_000L,
            )
        )
        assertEquals(1, json.getInt("version"))
        assertEquals("your name is vamsi", json.getJSONArray("facts").getJSONObject(0).getString("text"))
        assertEquals("USER_ASKED", json.getJSONArray("facts").getJSONObject(0).getString("source"))
        assertEquals("1970-01-01T00:00:01Z", json.getJSONArray("conversations").getJSONObject(0).getString("time"))
        assertEquals("hello!", json.getJSONArray("conversations").getJSONObject(0).getString("sahu"))
    }
}
