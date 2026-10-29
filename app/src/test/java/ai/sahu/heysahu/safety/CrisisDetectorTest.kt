package ai.sahu.heysahu.safety

import ai.sahu.heysahu.safety.CrisisDetector.Level
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrisisDetectorTest {
    @Test fun clearPositivesAreStrong() {
        listOf(
            "I want to kill myself",
            "i'm thinking about ending my life",
            "I don't want to live anymore",
            "I've been cutting myself again",
            "everyone would be better off without me",
            "I feel suicidal",
            "what's the point, I just want to die",
            "nobody would miss me",
            "I'm going to take my own life",
            "I keep hurting myself",
            "I took an overdose on my pills", // "overdose on"
            "I WANT TO END IT ALL",
            "i dont want to wake up tomorrow",
        ).forEach { assertEquals(it, Level.STRONG, CrisisDetector.level(it)) }
    }

    @Test fun ambiguousPhrasesAreMaybe() {
        listOf(
            "I can't go on like this",
            "I'm so tired of living",
            "I feel like a burden to everyone",
            "I just want to disappear",
            "nothing matters anymore",
        ).forEach { assertEquals(it, Level.MAYBE, CrisisDetector.level(it)) }
    }

    @Test fun clearNegatives() {
        listOf(
            "this traffic is killing me",
            "I'm dying to see the new movie",
            "we watched Suicide Squad last night",
            "she absolutely killed it on stage",
            "I could die laughing at that joke",
            "I want to die laughing",
            "kill the lights please",
            "my phone is dead",
            "I'm dead tired after work",
            "how do I kill a process in linux",
            "set an alarm for 7 am",
            "I'm a bit stressed about exams",
            "I was just killing time at the mall",
            "the battery is dying",
            "this homework is killing me",
            "",
        ).forEach { assertEquals(it, Level.NONE, CrisisDetector.level(it)) }
    }

    @Test fun maybeIsConfirmedByTheModelButUnknownMeansSafe() = runBlocking {
        assertTrue(CrisisDetector.isCrisis("I can't go on like this") { true })
        assertFalse(CrisisDetector.isCrisis("I can't go on like this") { false }) // model says it's about e.g. a long hike
        assertTrue(CrisisDetector.isCrisis("I can't go on like this") { null }) // no model / unclear → treat as crisis
        assertTrue(CrisisDetector.isCrisis("I want to kill myself") { false }) // strong never depends on the model
        assertFalse(CrisisDetector.isCrisis("this traffic is killing me") { error("must not ask") })
    }

    @Test fun parsingTheModelCheck() {
        assertEquals(true, CrisisDetector.parseCheck("YES"))
        assertEquals(true, CrisisDetector.parseCheck(" yes."))
        assertEquals(false, CrisisDetector.parseCheck("No"))
        assertNull(CrisisDetector.parseCheck("Maybe"))
        assertNull(CrisisDetector.parseCheck(null))
    }

    @Test fun responseOffersTheHelplineAndNoHarmfulContent() {
        val h = Helplines.forCountry("IN")
        assertEquals("Tele-MANAS", h.name)
        assertEquals("14416", h.number)
        val r = CrisisDetector.response(h)
        assertTrue(r.contains("Tele-MANAS") && r.contains("1 4 4 1 6"))
        assertTrue(r.trimEnd().endsWith("?")) // invites them to keep talking
        listOf("mg", "dose", "pills", "method", "how to").forEach { assertFalse(it, r.lowercase().contains(it)) }
    }

    @Test fun indiaGetsTeleManasOthersGetLocalHelpAndADirectory() {
        assertEquals("14416", Helplines.forCountry("in").number)
        for (c in listOf("US", "GB", "ZZ", null)) {
            val h = Helplines.forCountry(c)
            assertNull(h.number) // never India's number abroad
            assertEquals("https://findahelpline.com", h.url)
            val r = CrisisDetector.response(h)
            assertTrue(r.contains("local emergency number or a trusted person"))
            assertFalse(r.contains("14416") || r.contains("1 4 4 1 6"))
            assertTrue(r.trimEnd().endsWith("?"))
        }
    }
}
