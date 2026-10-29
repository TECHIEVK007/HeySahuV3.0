package ai.sahu.heysahu.tools

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.max
import kotlin.math.min

/**
 * Pure parsers for spoken commands. Input is ASR-style text ("set an alarm for seven thirty a m") or what an LLM
 * passes ("07:30", "7:30 PM", "5 minutes").
 */
object Parsing {
    private val ONES = mapOf(
        "zero" to 0, "oh" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "a" to 1, "an" to 1,
    )
    private val TENS = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

    /** "a.m." / "a m" → "am", digits split from letters, punctuation → spaces, lowercase. */
    fun normalize(text: String): String = text.lowercase()
        .replace('’', '\'')
        .replace(Regex("\\b([ap])\\.? ?m\\.?(?=\\s|$)"), "$1m")
        .replace(Regex("(\\d)(am|pm)\\b"), "$1 $2")
        .replace(Regex("o'? ?clock"), "")
        .replace(Regex("[^a-z0-9:' ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** Reads a number (digits or words, 0–99) starting at [i]. Returns value and tokens consumed. */
    fun number(tokens: List<String>, i: Int): Pair<Int, Int>? {
        val t = tokens.getOrNull(i) ?: return null
        t.toIntOrNull()?.let { return it to 1 }
        TENS[t]?.let { tens ->
            val unit = tokens.getOrNull(i + 1)?.let { ONES[it] }
            return if (unit != null && unit in 1..9 && tokens[i + 1] !in setOf("a", "an")) (tens + unit) to 2 else tens to 1
        }
        ONES[t]?.let { return it to 1 }
        return null
    }

    data class ClockTime(val hour: Int, val minute: Int, val meridiem: Boolean) // meridiem: am/pm (or noon…) was said

    /** Finds a clock time anywhere in [text]: "7", "7:30", "seven thirty pm", "half past six", "quarter to eight", "noon". */
    fun clockTime(text: String): ClockTime? {
        val t = normalize(text)
        if (Regex("\\b(noon|midday)\\b").containsMatchIn(t)) return ClockTime(12, 0, true)
        if (Regex("\\bmidnight\\b").containsMatchIn(t)) return ClockTime(0, 0, true)
        val tokens = t.split(' ')
        val pm = Regex("\\b(pm|evening|tonight|night|afternoon)\\b").containsMatchIn(t)
        val am = Regex("\\b(am|morning)\\b").containsMatchIn(t)
        fun withMeridiem(h: Int, m: Int): ClockTime? {
            if (h !in 0..23 || m !in 0..59) return null
            val hour = when {
                pm && h in 1..11 -> h + 12
                am && h == 12 -> 0
                else -> h
            }
            return ClockTime(hour, m, am || pm || h > 12 || h == 0)
        }
        for (i in tokens.indices) {
            val tok = tokens[i]
            // 7:30
            Regex("^(\\d{1,2}):(\\d{2})$").find(tok)?.let { return withMeridiem(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            // half past six / quarter to eight / ten past seven
            if (tokens.getOrNull(i + 1) in setOf("past", "after", "to", "before")) {
                val before = tokens[i + 1] in setOf("to", "before")
                val mins = when (tok) {
                    "half" -> 30
                    "quarter" -> 15
                    else -> number(tokens, i)?.takeIf { it.second == 1 }?.first
                }
                val h = number(tokens, i + 2)?.first
                if (mins != null && h != null && h in 1..12) {
                    return if (before) withMeridiem(if (h == 1) 12 else h - 1, 60 - mins) else withMeridiem(h, mins)
                }
            }
        }
        // "seven thirty", "7 30", "seven oh five", "7" — the first number that can be an hour, optional minutes after it.
        val skip = setOf("a", "an") // "set an alarm" is not 1 o'clock
        var i = 0
        while (i < tokens.size) {
            if (tokens[i] in skip) { i++; continue }
            val (h, n) = number(tokens, i) ?: run { i++; null } ?: continue
            if (h !in 0..23) { i += n; continue }
            val next = tokens.getOrNull(i + n)
            if (next in setOf("minute", "minutes", "min", "mins", "second", "seconds", "hour", "hours")) { i += n + 1; continue }
            var m = 0
            number(tokens, i + n)?.let { (mm, _) ->
                // "seven oh five" = 7:05, "seven thirty" = 7:30
                if (tokens[i + n] == "oh") number(tokens, i + n + 1)?.let { m = it.first } else if (mm in 0..59 && tokens[i + n] !in skip) m = mm
            }
            return withMeridiem(h, m)
        }
        return null
    }

    /**
     * The next moment matching [time] after [now]. Without am/pm, "7" means whichever of 7:00 or 19:00 comes first.
     */
    fun nextOccurrence(time: ClockTime, now: LocalDateTime): LocalDateTime {
        val candidates = if (time.meridiem || time.hour >= 12) listOf(time.hour) else listOf(time.hour, time.hour + 12)
        return candidates.map { h ->
            val at = now.toLocalDate().atTime(LocalTime.of(h % 24, time.minute))
            if (at.isAfter(now)) at else at.plusDays(1)
        }.minOrNull()!!
    }

    /** "5 minutes", "an hour and a half", "half an hour", "1 hour 30 minutes", "ninety seconds", "two minute". */
    fun duration(text: String): Duration? {
        var t = normalize(text)
        var total = Duration.ZERO
        var found = false
        val halfHour = Regex("\\bhalf an? hour\\b")
        if (halfHour.containsMatchIn(t)) {
            total += Duration.ofMinutes(30)
            found = true
            t = t.replace(halfHour, " ") // so "an hour" isn't counted again below
        }
        val tokens = t.trim().split(Regex(" +"))
        var i = 0
        while (i < tokens.size) {
            val parsed = number(tokens, i)
            if (parsed == null) { i++; continue }
            var (n, used) = parsed
            // "twenty five" handled by number(); "one hundred" etc. aren't needed for timers.
            val unit = tokens.getOrNull(i + used)
            val d = when (unit) {
                "hour", "hours", "hr", "hrs" -> Duration.ofHours(n.toLong())
                "minute", "minutes", "min", "mins" -> Duration.ofMinutes(n.toLong())
                "second", "seconds", "sec", "secs" -> Duration.ofSeconds(n.toLong())
                else -> null
            }
            if (d != null) {
                total += d
                found = true
                used++
                // "an hour and a half"
                if (tokens.getOrNull(i + used) == "and" && tokens.getOrNull(i + used + 1) in setOf("a", "an") && tokens.getOrNull(i + used + 2) == "half") {
                    total += d.dividedBy(2)
                    used += 3
                }
            }
            i += used
        }
        return total.takeIf { found && !it.isZero }
    }

    data class EventWhen(val title: String, val start: LocalDateTime?)

    private val WEEKDAYS = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    private val WHEN_MARKER = Regex("\\b(today|tonight|tomorrow|day after tomorrow|on|at|next|this|from|by|${WEEKDAYS.joinToString("|")})\\b")

    /** "dentist tomorrow at 5 pm" → title "dentist", start tomorrow 17:00. Day-only → 9:00; bare hours 1–7 → PM. */
    fun event(details: String, now: LocalDateTime): EventWhen {
        val t = normalize(details)
        val title = t.substring(0, WHEN_MARKER.find(t)?.range?.first ?: t.length).trim().ifEmpty { t }
        val today = now.toLocalDate()
        val day = when {
            Regex("\\bday after tomorrow\\b").containsMatchIn(t) -> today.plusDays(2)
            Regex("\\btomorrow\\b").containsMatchIn(t) -> today.plusDays(1)
            Regex("\\b(today|tonight)\\b").containsMatchIn(t) -> today
            else -> WEEKDAYS.indexOfFirst { Regex("\\b$it\\b").containsMatchIn(t) }.takeIf { it >= 0 }?.let { idx ->
                val diff = (idx + 1 - today.dayOfWeek.value + 7) % 7
                today.plusDays(if (diff == 0) 7L else diff.toLong())
            }
        }
        // Only look for a time after the title, so "lunch with 2 friends" isn't 2 o'clock.
        val rest = t.removePrefix(title)
        val time = clockTime(rest)?.let { if (!it.meridiem && it.hour in 1..7) it.copy(hour = it.hour + 12, meridiem = true) else it }
        val start = when {
            day != null -> day.atTime(time?.hour ?: 9, time?.minute ?: 0)
            time != null -> nextOccurrence(time, now)
            else -> null
        }
        return EventWhen(title, start)
    }

    /** "7:05 AM" style, for speech. */
    fun spoken(time: LocalTime): String {
        val h12 = if (time.hour % 12 == 0) 12 else time.hour % 12
        return "%d:%02d %s".format(h12, time.minute, if (time.hour < 12) "AM" else "PM")
    }

    fun spoken(d: Duration): String = buildList {
        val total = d.seconds // toMinutesPart() etc. need API 31
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        if (h > 0) add("$h hour${if (h == 1L) "" else "s"}")
        if (m > 0) add("$m minute${if (m == 1L) "" else "s"}")
        if (s > 0) add("$s second${if (s == 1L) "" else "s"}")
    }.joinToString(" and ")
}

/** Fuzzy name matching for contacts and apps ("amma" ↔ "Amma (Mom)", "you tube" ↔ "YouTube"). */
object Fuzzy {
    fun normalize(s: String) = s.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** 0..1; 1 = same name. Considers whole names, single words and space-insensitive forms. */
    fun score(query: String, candidate: String): Double {
        val q = normalize(query)
        val c = normalize(candidate)
        if (q.isEmpty() || c.isEmpty()) return 0.0
        val qs = q.replace(" ", "")
        val cs = c.replace(" ", "")
        if (q == c || qs == cs) return 1.0
        val words = c.split(' ')
        if (q in words || words.any { it == qs }) return 0.92
        if (cs.startsWith(qs) && qs.length >= 3) return 0.85
        if (words.any { it.startsWith(qs) } && qs.length >= 3) return 0.82
        val best = max(similarity(qs, cs), words.maxOf { similarity(qs, it) })
        return if (best >= 0.75) best * 0.8 else 0.0
    }

    /** Best candidates: everything tied with the top score (≥ [min]). Several = ambiguous, ask the user. */
    fun <T> best(query: String, items: List<T>, name: (T) -> String, min: Double = 0.6): List<T> {
        val scored = items.map { it to score(query, name(it)) }.filter { it.second >= min }
        val top = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second >= top - 1e-9 }.map { it.first }
    }

    /** 1 - normalized Levenshtein distance. */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return 1.0 - dp[b.length].toDouble() / max(a.length, b.length)
    }
}
