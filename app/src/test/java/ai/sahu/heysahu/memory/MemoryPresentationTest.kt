package ai.sahu.heysahu.memory

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MemoryPresentationTest {
    @Test fun emptyMemoryAlwaysHasAVisibleLoadedState() = runBlocking {
        val states = memoryStates(flowOf(emptyList()), "") { error("no search") }.toList()
        assertEquals(listOf(MemoryLoadState.Loading, MemoryLoadState.Ready(emptyList(), emptyList())), states)
    }
    @Test fun databaseFailureHasARetryableState() = runBlocking {
        val states = memoryStates(flow { throw IllegalStateException("database unavailable") }, "") { emptyList() }.toList()
        assertEquals(listOf(MemoryLoadState.Loading, MemoryLoadState.Failed), states)
    }
    @Test fun searchFailureIsNotAnEmptyOrBlankScreen() = runBlocking {
        val states = memoryStates(flowOf(emptyList()), "test") { throw IllegalStateException() }.toList()
        assertEquals(MemoryLoadState.Failed, states.last())
    }
    @Test fun searchResultsCannotFallBackToUnrelatedMemories() = runBlocking {
        val all = listOf(MemoryFact(1, "your name is Demo", 0, FactSource.USER_ASKED))
        assertEquals(MemoryLoadState.Ready(all, emptyList()), memoryStates(flowOf(all), "absent") { emptyList() }.toList().last())
        assertEquals(MemoryLoadState.Ready(all, all), memoryStates(flowOf(all), "") { error("not searched") }.toList().last())
    }
    @Test(expected = CancellationException::class) fun cancellationIsNotDisplayedAsAnError() { runBlocking { memoryStates(flow { throw CancellationException() }, "") { emptyList() }.toList() }; Unit }
}
