package ai.sahu.heysahu.brain

/** Turns a token stream into speakable sentences as soon as each one is complete. */
class SentenceSplitter {
    private val buf = StringBuilder()

    /** Returns sentences completed by [chunk]. A sentence ends at .!? followed by whitespace, or at a newline. */
    fun add(chunk: String): List<String> {
        buf.append(chunk)
        val out = mutableListOf<String>()
        var i = 0
        while (i < buf.length) {
            val c = buf[i]
            val end = c == '\n' || (c in ".!?" && i + 1 < buf.length && buf[i + 1].isWhitespace())
            if (end) {
                clean(buf.substring(0, i + 1)).takeIf { it.isNotEmpty() }?.let(out::add)
                buf.delete(0, i + 1)
                i = 0
            } else {
                i++
            }
        }
        return out
    }

    /** Whatever is left once the stream ends. */
    fun flush(): String? = clean(buf.toString()).also { buf.clear() }.takeIf { it.isNotEmpty() }

    companion object {
        private val MARKDOWN = Regex("[*#`_~]")
        private val SYMBOLS = Regex("[\\p{So}\\uFE0F\\u200D]") // emoji and pictographs
        private val SPACES = Regex("\\s+")

        // The persona asks for plain text, but the model doesn't always comply; never read markup aloud.
        fun clean(s: String) = s.replace(MARKDOWN, "").replace(SYMBOLS, "").replace(SPACES, " ").trim()
    }
}
