package ai.sahu.heysahu.wake

/**
 * Wake-word tuning. Boost: higher = easier to trigger (more false wakes).
 * Threshold (0..1): higher = harder to trigger (more missed wakes).
 * Tags match the @TAG of each line in assets/kws/keywords.txt.
 */
object WakeConfig {
    const val HEY_SAHU_BOOST = 1.5f
    const val HEY_SAHU_THRESHOLD = 0.25f
    const val SAHANA_BOOST = 1.5f
    const val SAHANA_THRESHOLD = 0.25f
    // Any tag not listed above.
    const val DEFAULT_BOOST = 1.5f
    const val DEFAULT_THRESHOLD = 0.25f

    const val NUM_TRAILING_BLANKS = 2
    const val MAX_ACTIVE_PATHS = 4
    const val NUM_THREADS = 1

    /** Back to Idle if nothing follows a wake word within this time. */
    const val LISTENING_TIMEOUT_MS = 5_000L

    const val SAMPLE_RATE = 16_000
    const val MODEL_DIR = "kws"
    const val KEYWORDS_FILE = "$MODEL_DIR/keywords.txt"

    fun boost(tag: String) = when (tag) {
        "HEY_SAHU" -> HEY_SAHU_BOOST
        "SAHANA" -> SAHANA_BOOST
        else -> DEFAULT_BOOST
    }

    fun threshold(tag: String) = when (tag) {
        "HEY_SAHU" -> HEY_SAHU_THRESHOLD
        "SAHANA" -> SAHANA_THRESHOLD
        else -> DEFAULT_THRESHOLD
    }

    /** Turns keywords.txt lines ("▁HE Y ▁SA H U @HEY_SAHU") into sherpa's runtime keyword string with per-tag tuning. */
    fun keywordsWithTuning(fileText: String): String =
        fileText.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("/") { line ->
            val tokens = line.substringBefore('@').trim()
            val tag = line.substringAfter('@', "").trim()
            if (tag.isEmpty()) "$tokens :$DEFAULT_BOOST #$DEFAULT_THRESHOLD"
            else "$tokens :${boost(tag)} #${threshold(tag)} @$tag"
        }
}
