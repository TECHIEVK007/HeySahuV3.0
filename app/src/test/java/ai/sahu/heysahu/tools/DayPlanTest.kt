package ai.sahu.heysahu.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class DayPlanTest {
    private val now = LocalDateTime.of(2026, 10, 29, 9, 30)
    private fun ev(title: String, h: Int, m: Int = 0, mins: Long = 60, allDay: Boolean = false) =
        DayPlan.Event(title, now.withHour(h).withMinute(m), now.withHour(h).withMinute(m).plusMinutes(mins), allDay)

    @Test fun clearDay() {
        assertEquals("Your calendar is clear for the rest of today.", DayPlan.speech(emptyList(), null, now))
    }

    @Test fun eventsInOrderSkippingFinishedOnes() {
        val events = listOf(ev("Gym", 18), ev("Standup", 10), ev("Breakfast", 8), ev("Lunch with Priya", 13))
        assertEquals(
            "You have 3 things left today: Standup at 10:00 AM, Lunch with Priya at 1:00 PM, and Gym at 6:00 PM. Busy one. Remember to take a break.",
            DayPlan.speech(events, null, now),
        )
    }

    @Test fun nowAllDayAndAlarm() {
        val events = listOf(ev("Workshop", 9, 0, mins = 120), ev("Diwali", 0, allDay = true))
        val s = DayPlan.speech(events, now.plusDays(1).withHour(6).withMinute(30), now)
        assertEquals("You have one thing left today: Workshop, happening now. All day: Diwali. Your next alarm is at 6:30 AM tomorrow.", s)
    }

    @Test fun longDaysAreCapped() {
        val events = (10..16).map { ev("Meeting $it", it) }
        assertTrue(DayPlan.speech(events, null, now).contains("Plus 3 more."))
    }

    @Test fun ruleParserRoutesToIt() {
        listOf("plan my day", "What does my day look like?", "what do I have today", "what's on my calendar today").forEach {
            assertEquals(it, ToolCall("plan_my_day"), RuleParser.parse(it))
        }
    }
}
