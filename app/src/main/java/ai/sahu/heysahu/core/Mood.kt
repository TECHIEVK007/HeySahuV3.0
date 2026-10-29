package ai.sahu.heysahu.core

import java.time.LocalTime

/** How the user seems this turn. */
enum class Emotion(val promptNote: String?) {
    HAPPY("the user sounds happy"),
    SAD("the user sounds sad"),
    STRESSED("the user sounds stressed"),
    EXCITED("the user sounds excited"),
    NEUTRAL(null);

    companion object {
        fun fromTag(tag: String?): Emotion? = entries.firstOrNull { tag?.trim()?.uppercase()?.startsWith(it.name) == true }
    }
}

/**
 * Sahu's own expression, bounded: a gentle reflection of the user's mood that wears off ([MOOD_TTL_MS]).
 * Purely visual; it never changes what tools do or how risky actions are handled.
 */
enum class Mood { NEUTRAL, HAPPY, CARING, EXCITED, SLEEPY }

object Moods {
    const val MOOD_TTL_MS = 10 * 60_000L

    fun forEmotion(e: Emotion) = when (e) {
        Emotion.HAPPY -> Mood.HAPPY
        Emotion.SAD, Emotion.STRESSED -> Mood.CARING
        Emotion.EXCITED -> Mood.EXCITED
        Emotion.NEUTRAL -> Mood.NEUTRAL
    }

    /** 11 PM – 5 AM. */
    fun isNight(t: LocalTime) = t.hour >= 23 || t.hour < 5

    /** What the robot shows: sleepy at night unless it's caring for the user. */
    fun effective(mood: Mood, now: LocalTime) = if (isNight(now) && mood != Mood.CARING) Mood.SLEEPY else mood
}

/** Fast keyword rules; NEUTRAL when unsure (the caller may then ask the on-device model for a one-word tag). */
object EmotionRules {
    private fun r(vararg w: String) = Regex("\\b(${w.joinToString("|")})\\b")

    private val STRESSED = r(
        "stress(ed|ful)?", "anxious", "anxiety", "overwhelm(ed|ing)?", "worried", "worry(ing)?", "panic(king)?",
        "pressure", "deadline", "can'?t cope", "nervous", "tense", "burn(ed|t)? out", "frustrat(ed|ing)",
    )
    private val SAD = r(
        "sad", "lonely", "alone", "upset", "crying", "cried", "heartbroken", "depressed", "(feeling|feel|so|bit) down",
        "miss (him|her|them|you|home)", "hurt my feelings", "unhappy", "miserable", "grief", "lost my", "passed away", "broke up",
    )
    private val EXCITED = r(
        "excited", "can'?t wait", "omg", "amazing news", "guess what", "woo+", "yay+", "so pumped", "thrilled", "got (the|a) job",
        "got (in|selected|promoted)", "we won", "i won",
    )
    private val HAPPY = r(
        "happy", "glad", "great day", "good day", "feeling good", "feel good", "awesome", "wonderful", "love it", "thank(s| you)",
        "grateful", "relieved", "proud",
    )
    private val NEGATED = Regex("\\b(not|never|don'?t|didn'?t|isn'?t|wasn'?t|no longer) (so |very |that |really )?(happy|glad|excited|good|great)\\b")

    fun classify(text: String): Emotion {
        val t = text.lowercase().replace('’', '\'')
        return when {
            STRESSED.containsMatchIn(t) -> Emotion.STRESSED
            SAD.containsMatchIn(t) || NEGATED.containsMatchIn(t) -> Emotion.SAD
            EXCITED.containsMatchIn(t) || t.count { it == '!' } >= 2 -> Emotion.EXCITED
            HAPPY.containsMatchIn(t) -> Emotion.HAPPY
            else -> Emotion.NEUTRAL
        }
    }

    /** Worth asking the model when rules say NEUTRAL but the user is talking about how they feel. */
    fun worthModelCheck(text: String) = Regex("\\b(i feel|i'?m feeling|feeling|i'?m so|i am so|my day|today was)\\b").containsMatchIn(text.lowercase())
}

/** Greeting on app open: time of day, plus the user's name if a stored fact says it. */
object Greeting {
    private val NAME = Regex("^your name is ([\\p{L}][\\p{L}'\\- ]{0,30})$", RegexOption.IGNORE_CASE)
    private val CALL_ME = Regex("^(?:you want to be called|you like to be called|call you) ([\\p{L}][\\p{L}'\\-]{0,20})$", RegexOption.IGNORE_CASE)

    /** From facts stored addressed to the user ("your name is vamsi"). Newest first in [facts]. */
    fun nameFrom(facts: List<String>): String? = facts.firstNotNullOfOrNull { f ->
        val t = f.trim().trimEnd('.')
        (CALL_ME.find(t) ?: NAME.find(t))?.groupValues?.get(1)?.trim()?.split(' ')?.firstOrNull()
            ?.replaceFirstChar { it.uppercase() }
    }

    fun text(now: LocalTime, name: String?): String {
        val part = when (now.hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Hey"
        }
        val who = name?.let { ", $it" }.orEmpty()
        val tail = if (Moods.isNight(now)) " It's late. Anything on your mind?" else " What's on your mind?"
        return "$part$who!$tail"
    }
}
