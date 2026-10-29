package ai.sahu.heysahu.memory

import ai.sahu.heysahu.brain.Brain
import ai.sahu.heysahu.brain.Persona
import android.content.Context
import ai.sahu.heysahu.core.SahuLog as Log

/**
 * Memory voice commands (handled before the LLM) and consent-based suggestions.
 * Nothing is saved without an explicit "remember" or a "yes". Main thread only.
 */
class MemoryAgent(private val store: MemoryStore) {
    /** What Sahu says, and whether to listen for an answer right after. */
    data class Reply(val speech: String, val listenForAnswer: Boolean = false)

    private sealed interface Pending {
        data class Forget(val fact: MemoryFact) : Pending
        data class Save(val text: String) : Pending
    }

    private var pending: Pending? = null
    private var turnsSinceSuggestion = SUGGEST_EVERY // allow a suggestion on the first eligible turn

    fun clearPending() {
        pending = null
    }

    /** A reply if [text] is a memory command or an answer to Sahu's question; null to let the LLM answer. */
    suspend fun handle(text: String): Reply? {
        pending?.let { p ->
            pending = null
            when (MemoryText.answer(text)) {
                true -> return when (p) {
                    is Pending.Forget -> {
                        store.delete(p.fact)
                        Reply("Okay, I've forgotten that.")
                    }
                    is Pending.Save -> {
                        store.remember(p.text, FactSource.SAHU_ASKED)
                        Reply("Got it, I'll remember that.")
                    }
                }
                false -> return Reply(if (p is Pending.Forget) "Okay, I'll keep it." else "Okay, I won't.")
                null -> Unit // not an answer: drop the question and treat this as a new message
            }
        }
        return when (val c = MemoryText.parse(text)) {
            is MemoryText.Command.Remember -> {
                store.remember(c.fact, FactSource.USER_ASKED)
                Reply("Okay, I'll remember that ${c.fact}.")
            }
            is MemoryText.Command.Forget -> {
                val best = store.search(c.query, 1).firstOrNull()
                    ?: return Reply("I don't have anything saved about that.")
                pending = Pending.Forget(best)
                Reply("Do you want me to forget that ${best.text}?", listenForAnswer = true)
            }
            is MemoryText.Command.Recall -> {
                val facts = if (MemoryText.isAboutUser(c.query)) store.recent(5) else store.search(c.query, 5)
                if (facts.isEmpty()) {
                    Reply("I don't remember anything about that yet.")
                } else {
                    store.markUsed(facts)
                    Reply("Here's what I remember. " + facts.joinToString(" ") { MemoryText.sentence(it.text) })
                }
            }
            null -> null
        }
    }

    /**
     * After an LLM turn: maybe ask to remember a durable fact from [userText]. At most one question per
     * [SUGGEST_EVERY] turns; returns the question to speak, or null.
     */
    suspend fun suggest(brain: Brain, userText: String): String? {
        turnsSinceSuggestion++
        if (turnsSinceSuggestion < SUGGEST_EVERY || !MemoryText.looksPersonal(userText)) return null
        val raw = try {
            brain.complete(Persona.FACT_EXTRACTION_PROMPT, "Message: \"$userText\"")
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (e: LinkageError) {
            Log.w(TAG, "fact extraction runtime unavailable", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "fact extraction failed", e)
            null
        } ?: return null
        val fact = parseExtracted(raw) ?: return null
        if (store.search(fact, 1).firstOrNull()?.text.equals(fact, ignoreCase = true)) return null // already known
        Log.i(TAG, "suggesting: $fact")
        pending = Pending.Save(fact)
        turnsSinceSuggestion = 0
        return "Should I remember that $fact?"
    }

    companion object {
        private const val TAG = "SahuMemory"
        const val SUGGEST_EVERY = 5

        @Volatile private var instance: MemoryAgent? = null

        /** Process-wide, so the pending question and the suggestion cadence survive the voice service restarting. */
        fun get(context: Context): MemoryAgent = instance ?: synchronized(this) {
            instance ?: MemoryAgent(MemoryStore.get(context)).also { instance = it }
        }

        /** The LLM's answer → a fact addressed to the user, or null for NONE / anything malformed. */
        fun parseExtracted(raw: String): String? {
            val t = raw.trim().trim('"', '\'', '.', ' ').lineSequence().firstOrNull()?.trim().orEmpty()
            if (t.isEmpty() || t.uppercase().startsWith("NONE") || t.length > 120) return null
            val lower = t.replaceFirstChar { it.lowercase() }
            return lower.takeIf { it.startsWith("your ") || it.startsWith("you ") || it.startsWith("you're ") }
        }
    }
}
