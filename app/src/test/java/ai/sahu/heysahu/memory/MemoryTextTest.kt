package ai.sahu.heysahu.memory

import ai.sahu.heysahu.memory.MemoryText.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTextTest {
    @Test fun rememberCommands() {
        assertEquals(Command.Remember("your sister's name is priya"), MemoryText.parse("Remember that my sister's name is Priya"))
        assertEquals(Command.Remember("you are allergic to peanuts"), MemoryText.parse("REMEMBER I AM ALLERGIC TO PEANUTS"))
        assertEquals(Command.Remember("you're vegetarian"), MemoryText.parse("Hey Sahu, please remember that I'm vegetarian."))
        assertEquals(Command.Remember("you like filter coffee"), MemoryText.parse("can you remember i like filter coffee please"))
    }

    @Test fun forgetCommands() {
        assertEquals(Command.Forget("my sister"), MemoryText.parse("Forget about my sister"))
        assertEquals(Command.Forget("i like coffee"), MemoryText.parse("please forget that I like coffee"))
        assertEquals(Command.Forget("peanuts"), MemoryText.parse("Sahana, forget peanuts"))
    }

    @Test fun recallCommands() {
        assertEquals(Command.Recall("my sister"), MemoryText.parse("What do you remember about my sister?"))
        assertEquals(Command.Recall("me"), MemoryText.parse("what do you know about me"))
        assertTrue(MemoryText.isAboutUser("me"))
        assertFalse(MemoryText.isAboutUser("my sister"))
    }

    @Test fun ordinaryMessagesAreNotCommands() {
        assertNull(MemoryText.parse("Do you remember the first time we talked"))
        assertNull(MemoryText.parse("I always forget my keys"))
        assertNull(MemoryText.parse("How was your day"))
        assertNull(MemoryText.parse(""))
    }

    @Test fun yesNoAnswers() {
        assertEquals(true, MemoryText.answer("Yes"))
        assertEquals(true, MemoryText.answer("yeah go ahead"))
        assertEquals(true, MemoryText.answer("OKAY."))
        assertEquals(false, MemoryText.answer("No thanks"))
        assertEquals(false, MemoryText.answer("don't"))
        assertEquals(false, MemoryText.answer("never mind"))
        assertNull(MemoryText.answer("what's the weather"))
        assertNull(MemoryText.answer("nobody knows")) // "no" must be a whole word
    }

    @Test fun secondPersonOnlySwapsTheUsersWords() {
        assertEquals("you were born in pune", MemoryText.toSecondPerson("I was born in Pune"))
        assertEquals("your mom's birthday is in may", MemoryText.toSecondPerson("my mom's birthday is in May"))
        assertEquals("the meeting is at 8 am", MemoryText.toSecondPerson("the meeting is at 8 am")) // lone "am" untouched
    }

    @Test fun searchTermsDropFillerAndAreFtsSafe() {
        assertEquals(listOf("sister", "name"), MemoryText.searchTerms("What's my sister's name?"))
        // FTS operators/quotes can't leak into MATCH: only [a-z0-9] terms survive ("or" is a stop word).
        assertEquals(listOf("peanut", "allergy", "near"), MemoryText.searchTerms("peanut \"allergy\" OR * NEAR"))
        assertTrue(MemoryText.searchTerms("peanut allergy OR * NEAR -x").all { it.matches(Regex("[a-z0-9]+")) })
        assertEquals(emptyList<String>(), MemoryText.searchTerms("what do you know about me"))
    }

    @Test fun extractedFactParsing() {
        // Proper nouns keep their case; only the first letter is lowered.
        assertEquals("your sister's name is Priya", MemoryAgent.parseExtracted("Your sister's name is Priya."))
        assertEquals("you work at Infosys", MemoryAgent.parseExtracted("\"You work at Infosys\""))
        assertNull(MemoryAgent.parseExtracted("NONE"))
        assertNull(MemoryAgent.parseExtracted("none."))
        assertNull(MemoryAgent.parseExtracted("The user is tired today"))
        assertNull(MemoryAgent.parseExtracted(""))
    }
}
