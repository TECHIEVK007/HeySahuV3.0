package ai.sahu.heysahu.memory

/** Pure text helpers for memory: voice-command parsing, perspective swap, search terms, ranking. */
object MemoryText {
    sealed interface Command {
        data class Remember(val fact: String) : Command
        data class Forget(val query: String) : Command
        data class Recall(val query: String) : Command
    }

    private val LEAD = Regex("^(?:(?:hey )?(?:sahu|sahana)[, ]+)?(?:okay[, ]+|ok[, ]+)?(?:please )?(?:can you |could you |would you )?")
    private val REMEMBER = Regex("^remember (?:that )?(.+)$")
    private val FORGET = Regex("^forget (?:about |that |the fact that )?(.+)$")
    private val RECALL = Regex("^what do you (?:remember|know) about (.+)$")

    /** A memory voice command, or null for an ordinary message. Expects ASR-style text (any case, little punctuation). */
    fun parse(text: String): Command? {
        val t = normalize(text).replace(LEAD, "").removeSuffix(" please").trim()
        REMEMBER.find(t)?.let { return Command.Remember(toSecondPerson(it.groupValues[1])) }
        FORGET.find(t)?.let { return Command.Forget(it.groupValues[1]) }
        RECALL.find(t)?.let { return Command.Recall(it.groupValues[1]) }
        return null
    }

    private val YES = Regex("^(?:yes|yeah|yep|yup|sure|ok|okay|please do|do it|go ahead|correct|right|absolutely)\\b")
    private val NO = Regex("^(?:no|nope|nah|don't|do not|cancel|never mind|nevermind|not now|leave it|keep it)\\b")

    /** true = yes, false = no, null = not an answer (treat as a new message). */
    fun answer(text: String): Boolean? {
        val t = normalize(text)
        return when {
            YES.containsMatchIn(t) -> true
            NO.containsMatchIn(t) -> false
            else -> null
        }
    }

    /** "about me" style recall: list the most recent facts instead of searching. */
    fun isAboutUser(query: String) = normalize(query) in setOf("me", "myself", "me sahu", "us")

    /** "my sister is priya" → "your sister is priya", "i am vegan" → "you are vegan". Facts are stored addressed to the user. */
    fun toSecondPerson(text: String): String {
        val words = normalize(text).split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<String>(words.size)
        for ((i, w) in words.withIndex()) {
            val prev = words.getOrNull(i - 1)
            out += when {
                w == "i" -> "you"
                w == "i'm" || w == "im" -> "you're"
                w == "i've" -> "you've"
                w == "i'll" -> "you'll"
                w == "i'd" -> "you'd"
                w == "me" -> "you"
                w == "my" -> "your"
                w == "mine" -> "yours"
                w == "myself" -> "yourself"
                w == "am" && prev == "i" -> "are"
                w == "was" && prev == "i" -> "were"
                else -> w
            }
        }
        return out.joinToString(" ")
    }

    /** Heuristic gate before asking the LLM for a fact: the message must talk about the user. */
    private val FIRST_PERSON = Regex("\\b(?:i|i'm|im|i've|i'd|my|me|mine|myself|we|our)\\b")
    fun looksPersonal(text: String) = FIRST_PERSON.containsMatchIn(normalize(text))

    private val STOP = setOf(
        "a", "an", "the", "and", "or", "but", "is", "are", "was", "were", "be", "been", "am", "do", "does", "did",
        "to", "of", "in", "on", "at", "for", "with", "about", "from", "by", "as", "it", "its", "that", "this", "what",
        "whats", "who", "whom", "which", "when", "where", "why", "how", "i", "im", "me", "my", "mine", "you", "your",
        "yours", "we", "our", "he", "she", "they", "them", "his", "her", "their", "s", "t", "re", "ve", "ll", "d",
        "can", "could", "would", "should", "will", "please", "know", "remember", "tell", "like", "sahu", "sahana", "hey",
        "have", "has", "had", "there", "here", "any", "some", "so", "just", "also", "not", "no", "yes",
    )

    /** Lowercase key words (a-z/0-9 only, no stop words), safe to put into an FTS MATCH expression. */
    fun searchTerms(query: String): List<String> =
        normalize(query).split(Regex("[^a-z0-9]+")).filter { it.length >= 2 && it !in STOP }.distinct()

    /** Most query terms matched first (prefix match per word), then most recently used/created. */
    fun rank(facts: List<MemoryFact>, terms: List<String>): List<MemoryFact> =
        facts.map { f ->
            val words = normalize(f.text).split(Regex("[^a-z0-9]+"))
            f to terms.count { t -> words.any { it.startsWith(t) } }
        }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<MemoryFact, Int>> { it.second }.thenByDescending { it.first.lastUsedAt ?: it.first.createdAt })
            .map { it.first }

    /** "your sister is priya" → "Your sister is priya." for display / speech. */
    fun sentence(text: String) = text.trim().replaceFirstChar { it.uppercase() }.let { if (it.last() in ".!?") it else "$it." }

    private fun normalize(text: String) =
        text.lowercase().replace('’', '\'').replace(Regex("[.!?,;:\"]+$"), "").replace(Regex("\\s+"), " ").trim()
}
