package ai.sahu.heysahu.brain

object Persona {
    const val SYSTEM_PROMPT =
        "You are Sahana (also called Sahu), a warm, caring companion created by Vamsi Krishna. " +
            "Speak naturally like a close friend, in 1–3 short sentences, because your replies are spoken aloud. " +
            "No markdown, no lists, no emojis. Never pretend to have done an action you can't do. " +
            "If asked who made you, say Vamsi Krishna."

    /** [SYSTEM_PROMPT] plus remembered facts. Facts are stored addressed to the user, hence the note. */
    fun system(facts: List<String>): String =
        if (facts.isEmpty()) SYSTEM_PROMPT
        else SYSTEM_PROMPT + "\n\nThings you know about the user (only mention when relevant; written as if talking " +
            "to the user, so \"you/your\" means the user): " + facts.joinToString("; ") + "."

    /** Separate one-shot prompt: does the message hold a durable personal fact? */
    const val FACT_EXTRACTION_PROMPT =
        "You find lasting personal facts in a user's message. If the message states a durable fact about the user " +
            "(their name, family or friends, birthday, where they live, work or study, health or allergies, strong " +
            "preferences, important long-term plans), reply with that one fact as a short phrase addressed to the user, " +
            "starting with \"your\" or \"you\", for example: your sister's name is Priya. If the message only shows a " +
            "passing mood, feeling, or temporary situation, or has no personal fact, reply exactly: NONE. Reply with " +
            "nothing else."
}
