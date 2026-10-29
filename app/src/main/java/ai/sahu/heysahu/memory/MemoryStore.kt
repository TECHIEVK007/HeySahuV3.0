package ai.sahu.heysahu.memory

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.flow.Flow

/** On-device memory: facts (with FTS search) and the conversation log. */
class MemoryStore(private val dao: MemoryDao, private val now: () -> Long = System::currentTimeMillis) {
    val facts: Flow<List<MemoryFact>> = dao.all()
    val turns: Flow<List<ConversationTurn>> = dao.turns()

    suspend fun remember(text: String, source: FactSource): MemoryFact {
        val fact = MemoryFact(text = text, createdAt = now(), source = source)
        return fact.copy(id = dao.insert(fact))
    }

    suspend fun update(fact: MemoryFact) { dao.update(fact); ai.sahu.heysahu.brain.Brains.invalidateContext() }
    suspend fun delete(fact: MemoryFact) { dao.delete(fact); ai.sahu.heysahu.brain.Brains.invalidateContext() }
    suspend fun forgetEverything() { dao.deleteAll(); ai.sahu.heysahu.brain.Brains.invalidateContext() }
    suspend fun deleteChats() = dao.deleteAllTurns()

    /** Everything Sahu stores about the user, as JSON (Settings › Privacy › Export). */
    suspend fun exportJson(): String = MemoryExport.toJson(dao.allFacts(), dao.allTurns(), now())
    suspend fun recent(n: Int) = dao.recent(n)

    /** Facts best matching [query]: FTS prefix match on its key words, ranked by how many of them each fact hits. */
    suspend fun search(query: String, limit: Int = 5): List<MemoryFact> {
        val terms = MemoryText.searchTerms(query)
        if (terms.isEmpty()) return emptyList()
        // Terms are [a-z0-9] only (see searchTerms), so this MATCH string can't inject FTS syntax.
        val candidates = dao.match(terms.joinToString(" OR ") { "$it*" })
        return MemoryText.rank(candidates, terms).take(limit)
    }

    suspend fun markUsed(facts: List<MemoryFact>) {
        if (facts.isNotEmpty()) dao.touch(facts.map { it.id }, now())
    }

    suspend fun saveTurn(user: String, assistant: String) =
        dao.insertTurn(ConversationTurn(user = user, assistant = assistant, createdAt = now()))

    companion object {
        @Volatile private var instance: MemoryStore? = null

        fun get(context: Context): MemoryStore = instance ?: synchronized(this) {
            instance ?: MemoryStore(
                Room.databaseBuilder(context.applicationContext, MemoryDb::class.java, "sahu-memory.db").build().dao()
            ).also { instance = it }
        }
    }
}
