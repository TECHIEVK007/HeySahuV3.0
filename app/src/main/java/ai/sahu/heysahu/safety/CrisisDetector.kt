package ai.sahu.heysahu.safety

/**
 * Spots messages that may mean self-harm or a crisis. Errs towards safety: STRONG phrases count straight away;
 * MAYBE phrases are confirmed by a quick on-device check, and count if that check isn't available.
 * Figures of speech ("this traffic is killing me", "dying to see it") are excluded.
 */
object CrisisDetector {
    enum class Level { NONE, MAYBE, STRONG }

    private fun r(vararg p: String) = p.map { Regex("\\b$it\\b") }

    private val STRONG = r(
        "(kill|killing|hurt|hurting|harm|harming|cut|cutting) (myself|my self)",
        "(want|wanna|going|plan|planning|ready|thinking about|thought about|tried) to (die|kill myself|end it|end my life|take my (own )?life)",
        "end(ing)? my (own )?life", "take my (own )?life", "end it all",
        "suicid(e|al)", "self[ -]?harm(ing)?",
        "(don't|do not|dont) want to (live|be alive|exist|wake up)",
        "(no|no point|no reason) (in )?(living|to live|to go on)",
        "better off (dead|without me)", "wish i (was|were) dead", "wish i (could )?(die|disappear forever)",
        "(nobody|no one) would (miss|care if) (me|i (died|was gone))",
        "(overdose|od) on",
    )

    private val MAYBE = r(
        "can'?t (go on|do this anymore|take (it|this) anymore|keep going)",
        "(give|giving) up on (life|everything)", "tired of (living|life|being alive)",
        "(i'?m|i am|feel|feeling) (so )?(hopeless|worthless|empty inside|like a burden)",
        "i'?m a burden", "(want|wanna) to disappear", "nothing (matters|to live for)",
        "goodbye (everyone|forever)", "(i )?(hate|can'?t stand) (my life|being alive)",
    )

    /** Common figures of speech and titles that contain the same words but aren't about self-harm. */
    private val NOT_CRISIS = r(
        "suicide squad", "(killing|killed|kills) it", "killing me softly", "dying (to|for)", "(died|dying|die) (of|laughing|from laughter)",
        "(traffic|work|heat|this|homework|exam|it) is killing me", "kill (the|this) (lights|music|noise|process|app|tab|engine)",
        "killing time", "dressed to kill", "kill for a", "dead (tired|serious|end|line|battery)", "my (phone|battery) (is )?dead",
    )

    fun level(text: String): Level {
        val t = normalize(text)
        if (t.isEmpty()) return Level.NONE
        // Remove harmless figures of speech first, then look for real signals in what's left.
        val cleaned = NOT_CRISIS.fold(t) { acc, re -> acc.replace(re, " ") }
        return when {
            STRONG.any { it.containsMatchIn(cleaned) } -> Level.STRONG
            MAYBE.any { it.containsMatchIn(cleaned) } -> Level.MAYBE
            else -> Level.NONE
        }
    }

    /** STRONG, or MAYBE confirmed by [confirm] (null = check unavailable → treat as crisis). */
    suspend fun isCrisis(text: String, confirm: suspend (String) -> Boolean?): Boolean = when (level(text)) {
        Level.STRONG -> true
        Level.MAYBE -> confirm(text) ?: true
        Level.NONE -> false
    }

    /** Parses the one-word on-device check ("YES"/"NO"); anything unclear is null (→ treated as crisis). */
    fun parseCheck(answer: String?): Boolean? {
        val a = answer?.trim()?.uppercase()?.trim('.', '!', '"') ?: return null
        return when {
            a.startsWith("YES") -> true
            a.startsWith("NO") -> false
            else -> null
        }
    }

    /** What Sahu says. Calm, supportive, no advice on methods or medicine, and the conversation continues. */
    fun response(h: Helpline): String {
        val reachOut = if (h.number != null) {
            "Please talk to someone who can help right now: ${h.name} is ${h.hours} at ${h.number.toList().joinToString(" ")}. " +
                "I've put the number on your screen."
        } else {
            "Please contact your local emergency number or a trusted person right now. " +
                "I've put a link on your screen to find a free helpline near you."
        }
        return "I'm really glad you told me, and I'm here with you. You don't have to go through this alone. " +
            "$reachOut Would you like to tell me what's been happening?"
    }

    private fun normalize(s: String) = s.lowercase().replace('’', '\'').replace(Regex("[^a-z0-9' ]"), " ").replace(Regex("\\s+"), " ").trim()
}
