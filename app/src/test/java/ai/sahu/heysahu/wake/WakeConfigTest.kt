package ai.sahu.heysahu.wake

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeConfigTest {
    @Test fun appliesPerTagTuning() {
        val out = WakeConfig.keywordsWithTuning("▁HE Y ▁SA H U @HEY_SAHU\n\n▁SA HA N A @SAHANA\n▁GO ▁HOME\n")
        assertEquals(
            "▁HE Y ▁SA H U :${WakeConfig.HEY_SAHU_BOOST} #${WakeConfig.HEY_SAHU_THRESHOLD} @HEY_SAHU/" +
                "▁SA HA N A :${WakeConfig.SAHANA_BOOST} #${WakeConfig.SAHANA_THRESHOLD} @SAHANA/" +
                "▁GO ▁HOME :${WakeConfig.DEFAULT_BOOST} #${WakeConfig.DEFAULT_THRESHOLD}",
            out,
        )
    }
}
