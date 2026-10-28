package ai.sahu.heysahu.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceProfileTest {
    private val gb = 1024L * 1024 * 1024

    @Test fun tiers() {
        assertEquals(BrainTier.FULL_LOCAL, DeviceProfile.tierFor(12 * gb, true))
        assertEquals(BrainTier.FULL_LOCAL, DeviceProfile.tierFor(DeviceProfile.FULL_LOCAL_MIN_RAM, true))
        assertEquals(BrainTier.HYBRID, DeviceProfile.tierFor(12 * gb, false))
        assertEquals(BrainTier.HYBRID, DeviceProfile.tierFor(4 * gb, true))
        assertEquals(BrainTier.COMMAND_ONLY, DeviceProfile.tierFor(2 * gb, true))
    }
}
