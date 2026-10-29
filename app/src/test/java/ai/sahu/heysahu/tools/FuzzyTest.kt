package ai.sahu.heysahu.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyTest {
    @Test fun contactNames() {
        val names = listOf("Amma", "Ammamma", "Amar Singh", "Ravi Kumar", "Priya (Work)")
        assertEquals(listOf("Amma"), Fuzzy.best("amma", names, { it }))
        assertEquals(listOf("Ravi Kumar"), Fuzzy.best("ravi", names, { it }))
        assertEquals(listOf("Priya (Work)"), Fuzzy.best("priya", names, { it }))
        assertEquals(listOf("Ravi Kumar"), Fuzzy.best("ravi kumaar", names, { it })) // ASR typo
        assertTrue(Fuzzy.best("zebra", names, { it }).isEmpty())
    }

    @Test fun sameNameTwiceIsAmbiguous() {
        assertEquals(2, Fuzzy.best("amma", listOf("Amma Home", "Amma Mobile", "Ammu"), { it }).size)
    }

    @Test fun appNamesIgnoreSpacing() {
        val apps = listOf("YouTube", "YouTube Music", "WhatsApp", "Google Maps", "Maps.me")
        assertEquals(listOf("YouTube"), Fuzzy.best("you tube", apps, { it }))
        assertEquals(listOf("WhatsApp"), Fuzzy.best("whats app", apps, { it }))
        assertEquals(listOf("Google Maps"), Fuzzy.best("google maps", apps, { it }))
    }
}
