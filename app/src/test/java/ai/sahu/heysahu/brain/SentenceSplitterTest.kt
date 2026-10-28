package ai.sahu.heysahu.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceSplitterTest {
    @Test fun emitsSentencesAsTokensArrive() {
        val s = SentenceSplitter()
        assertEquals(emptyList<String>(), s.add("Hey"))
        assertEquals(emptyList<String>(), s.add(" there."))  // no whitespace after '.' yet
        assertEquals(listOf("Hey there."), s.add(" How"))
        assertEquals(listOf("How are you?"), s.add(" are you? I'm"))
        assertEquals("I'm good", s.add(" good").let { s.flush() })
        assertNull(s.flush())
    }

    @Test fun keepsDecimalsTogetherAndPausesAtEllipsis() {
        val s = SentenceSplitter()
        assertEquals(listOf("It costs 3.5 dollars...", "maybe."), s.add("It costs 3.5 dollars... maybe. "))
    }

    @Test fun stripsMarkdownAndEmoji() {
        assertEquals("Sure, here it is!", SentenceSplitter.clean("**Sure**, here it is! 😊"))
        val s = SentenceSplitter()
        assertEquals(listOf("Line one", "Line two."), s.add("# Line one\nLine two. "))
    }
}
