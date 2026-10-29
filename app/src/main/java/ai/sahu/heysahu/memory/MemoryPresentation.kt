package ai.sahu.heysahu.memory

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

sealed interface MemoryLoadState {
    data object Loading : MemoryLoadState
    data class Ready(val all: List<MemoryFact>, val visible: List<MemoryFact>) : MemoryLoadState
    data object Failed : MemoryLoadState
}

/** Every state is visible in the UI, including a failed database/search. Cancellation is never an error. */
fun memoryStates(facts: Flow<List<MemoryFact>>, query: String, search: suspend (String) -> List<MemoryFact>): Flow<MemoryLoadState> =
    facts.map<List<MemoryFact>, MemoryLoadState> { all -> MemoryLoadState.Ready(all, if (query.isBlank()) all else search(query)) }
        .onStart { emit(MemoryLoadState.Loading) }
        .catch { if (it is CancellationException) throw it; emit(MemoryLoadState.Failed) }
