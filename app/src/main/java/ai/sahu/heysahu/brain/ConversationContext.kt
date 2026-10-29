package ai.sahu.heysahu.brain

/** Exact snapshots: removing a fact or changing an older turn must rebuild the native KV cache. */
object ConversationContext {
    fun matches(cachedHistory: List<Turn>, history: List<Turn>, cachedFacts: List<String>, facts: List<String>) =
        cachedHistory == history && cachedFacts == facts
}
