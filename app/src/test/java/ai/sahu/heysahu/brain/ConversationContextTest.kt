package ai.sahu.heysahu.brain

import org.junit.Assert.*
import org.junit.Test

class ConversationContextTest {
    private val turns = listOf(Turn("my name?", "Priya"), Turn("hi", "hello"))
    @Test fun deletedFactInvalidatesPrompt() {
        assertFalse(ConversationContext.matches(turns, turns, listOf("your name is Priya"), emptyList()))
    }
    @Test fun editedFactInvalidatesPrompt() {
        assertFalse(ConversationContext.matches(turns, turns, listOf("tea"), listOf("coffee")))
    }
    @Test fun olderHistoryChangeInvalidatesEvenWhenLastTurnMatches() {
        assertFalse(ConversationContext.matches(turns, turns.takeLast(1), emptyList(), emptyList()))
    }
    @Test fun identicalSnapshotsReuseContext() {
        assertTrue(ConversationContext.matches(turns, turns.toList(), listOf("tea"), listOf("tea")))
    }
}
