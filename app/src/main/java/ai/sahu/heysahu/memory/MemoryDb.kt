package ai.sahu.heysahu.memory

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

enum class FactSource { USER_ASKED, SAHU_ASKED }

/** A fact about the user, stored addressed to them ("your sister's name is Priya"). */
@Entity(tableName = "memory_facts")
data class MemoryFact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long,
    val source: FactSource,
    val lastUsedAt: Long? = null,
)

/** Full-text index over [MemoryFact.text]; Room keeps it in sync with triggers. */
@Fts4(contentEntity = MemoryFact::class)
@Entity(tableName = "memory_facts_fts")
data class MemoryFactFts(val text: String)

@Entity(tableName = "conversation_turns")
data class ConversationTurn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val user: String,
    val assistant: String,
    val createdAt: Long,
)

@Dao
interface MemoryDao {
    @Insert suspend fun insert(fact: MemoryFact): Long
    @Update suspend fun update(fact: MemoryFact)
    @Delete suspend fun delete(fact: MemoryFact)
    @Query("DELETE FROM memory_facts") suspend fun deleteAll()

    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC") fun all(): Flow<List<MemoryFact>>
    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC LIMIT :n") suspend fun recent(n: Int): List<MemoryFact>

    @Query(
        "SELECT memory_facts.* FROM memory_facts JOIN memory_facts_fts ON memory_facts.id = memory_facts_fts.rowid " +
            "WHERE memory_facts_fts MATCH :match LIMIT 100"
    )
    suspend fun match(match: String): List<MemoryFact>

    @Query("UPDATE memory_facts SET lastUsedAt = :time WHERE id IN (:ids)") suspend fun touch(ids: List<Long>, time: Long)

    @Query("SELECT * FROM memory_facts ORDER BY createdAt") suspend fun allFacts(): List<MemoryFact>
    @Query("SELECT * FROM conversation_turns ORDER BY createdAt") suspend fun allTurns(): List<ConversationTurn>
    @Query("DELETE FROM conversation_turns") suspend fun deleteAllTurns()

    @Insert suspend fun insertTurn(turn: ConversationTurn)
    @Query("SELECT * FROM conversation_turns ORDER BY createdAt") fun turns(): Flow<List<ConversationTurn>>
}

@Database(entities = [MemoryFact::class, MemoryFactFts::class, ConversationTurn::class], version = 1, exportSchema = false)
abstract class MemoryDb : RoomDatabase() {
    abstract fun dao(): MemoryDao
}
