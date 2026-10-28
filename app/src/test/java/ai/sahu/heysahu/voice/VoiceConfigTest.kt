package ai.sahu.heysahu.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceConfigTest {
    @Test fun levelMapsDbfsToZeroOne() {
        assertEquals(0f, VoiceConfig.level(0.0), 0f)
        assertEquals(0f, VoiceConfig.level(0.001), 0f) // -60 dBFS, below floor
        assertEquals(0.25f, VoiceConfig.level(0.01), 1e-4f) // -40 dBFS
        assertEquals(1f, VoiceConfig.level(1.0), 0f) // clipped
    }
}
