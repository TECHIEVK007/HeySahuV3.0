package ai.sahu.heysahu.tools

import java.time.LocalDateTime

/** Turns today's events and the next alarm into a short spoken plan. Pure, so it's unit-tested. */
object DayPlan {
    data class Event(val title: String, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean)

    private const val MAX_SPOKEN = 4

    fun speech(events: List<Event>, nextAlarm: LocalDateTime?, now: LocalDateTime): String {
        val allDay = events.filter { it.allDay }
        val timed = events.filter { !it.allDay && it.end.isAfter(now) }.sortedBy { it.start }
        val parts = mutableListOf<String>()
        when {
            timed.isEmpty() && allDay.isEmpty() -> parts += "Your calendar is clear for the rest of today."
            timed.isEmpty() -> parts += "Nothing scheduled at a set time for the rest of today."
            else -> {
                val spoken = timed.take(MAX_SPOKEN).map { e ->
                    if (!e.start.isAfter(now)) "${e.title}, happening now" else "${e.title} at ${Parsing.spoken(e.start.toLocalTime())}"
                }
                val list = if (spoken.size == 1) spoken.single() else spoken.dropLast(1).joinToString(", ") + ", and " + spoken.last()
                val more = (timed.size - MAX_SPOKEN).takeIf { it > 0 }?.let { " Plus $it more." }.orEmpty()
                val count = if (timed.size == 1) "one thing" else "${timed.size} things"
                parts += "You have $count left today: $list.$more"
            }
        }
        if (allDay.isNotEmpty()) parts += "All day: ${allDay.take(2).joinToString(" and ") { it.title }}."
        if (nextAlarm != null && nextAlarm.isAfter(now) && nextAlarm.isBefore(now.plusHours(24))) {
            val day = if (nextAlarm.toLocalDate() == now.toLocalDate()) "" else " tomorrow"
            parts += "Your next alarm is at ${Parsing.spoken(nextAlarm.toLocalTime())}$day."
        }
        if (timed.size >= 3) parts += "Busy one. Remember to take a break."
        return parts.joinToString(" ")
    }
}
