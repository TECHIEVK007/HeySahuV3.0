package ai.sahu.heysahu.memory

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real Room + SQLite FTS4 (Robolectric native SQLite), in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MemoryStoreTest {
    private lateinit var db: MemoryDb
    private lateinit var store: MemoryStore
    private var clock = 1_000L

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MemoryDb::class.java)
            .allowMainThreadQueries()
            .build()
        store = MemoryStore(db.dao()) { clock++ }
    }

    @After fun tearDown() = db.close()

    @Test fun searchFindsAndRanksByMatchedTerms() = runBlocking {
        store.remember("your sister's name is priya", FactSource.USER_ASKED)
        store.remember("you are allergic to peanuts", FactSource.USER_ASKED)
        store.remember("your sister lives in pune", FactSource.SAHU_ASKED)
        store.remember("you like filter coffee", FactSource.USER_ASKED)

        val hits = store.search("what is my sister's name")
        assertEquals("your sister's name is priya", hits.first().text) // matches "sister" and "name"
        assertEquals(setOf("your sister's name is priya", "your sister lives in pune"), hits.map { it.text }.toSet())

        assertEquals(listOf("you are allergic to peanuts"), store.search("peanut").map { it.text }) // prefix match
        assertTrue(store.search("what do you know about me").isEmpty()) // only stop words
        assertTrue(store.search("motorbikes").isEmpty())
    }

    @Test fun topFiveOnly() = runBlocking {
        repeat(8) { store.remember("your friend number $it likes cricket", FactSource.USER_ASKED) }
        assertEquals(5, store.search("cricket").size)
    }

    @Test fun ftsFollowsEditsAndDeletes() = runBlocking {
        val fact = store.remember("you like tea", FactSource.USER_ASKED)
        store.update(fact.copy(text = "you like masala chai"))
        assertTrue(store.search("tea").isEmpty())
        assertEquals(1, store.search("chai").size)

        store.delete(fact)
        assertTrue(store.search("chai").isEmpty())

        store.remember("your dog is bruno", FactSource.USER_ASKED)
        store.forgetEverything()
        assertTrue(store.facts.first().isEmpty())
        assertTrue(store.search("bruno").isEmpty())
    }

    @Test fun editingAndForgettingClearRetainedChatContext() = runBlocking {
        val fact = store.remember("your name is Priya", FactSource.USER_ASKED)
        fun seed() { ai.sahu.heysahu.brain.Brains.history += ai.sahu.heysahu.brain.Turn("name?", "Priya") }
        seed()
        store.update(fact.copy(text = "your name is Asha"))
        assertTrue(ai.sahu.heysahu.brain.Brains.history.isEmpty())
        seed()
        store.delete(fact)
        assertTrue(ai.sahu.heysahu.brain.Brains.history.isEmpty())
        seed()
        store.forgetEverything()
        assertTrue(ai.sahu.heysahu.brain.Brains.history.isEmpty())
    }

    @Test fun turnsAreLoggedInOrder() = runBlocking {
        store.saveTurn("hi", "hello!")
        store.saveTurn("how are you", "great, thanks")
        assertEquals(listOf("hi", "how are you"), store.turns.first().map { it.user })
    }
}
