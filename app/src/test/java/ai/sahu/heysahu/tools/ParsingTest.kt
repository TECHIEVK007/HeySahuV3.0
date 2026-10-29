package ai.sahu.heysahu.tools

import ai.sahu.heysahu.tools.Parsing.ClockTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

class ParsingTest {
    private val evening = LocalDateTime.of(2026, 10, 29, 20, 0) // a Thursday, 8 PM

    @Test fun clockTimesSpokenAndWritten() {
        assertEquals(ClockTime(7, 0, true), Parsing.clockTime("7 am"))
        assertEquals(ClockTime(7, 30, true), Parsing.clockTime("seven thirty a m"))
        assertEquals(ClockTime(19, 30, true), Parsing.clockTime("7:30 PM"))
        assertEquals(ClockTime(6, 5, false), Parsing.clockTime("six oh five"))
        assertEquals(ClockTime(6, 45, false), Parsing.clockTime("six forty five"))
        assertEquals(ClockTime(6, 30, false), Parsing.clockTime("half past six"))
        assertEquals(ClockTime(7, 45, false), Parsing.clockTime("quarter to eight"))
        assertEquals(ClockTime(12, 0, true), Parsing.clockTime("noon"))
        assertEquals(ClockTime(0, 0, true), Parsing.clockTime("12 am"))
        assertEquals(ClockTime(21, 0, true), Parsing.clockTime("nine at night"))
        assertEquals(ClockTime(17, 0, true), Parsing.clockTime("17:00"))
        assertEquals(ClockTime(7, 0, false), Parsing.clockTime("seven o'clock"))
        assertNull(Parsing.clockTime("whenever you like"))
    }

    @Test fun bareHourMeansTheNextOne() {
        // At 8 PM, "7" is 7 AM tomorrow; "9" is 9 PM today.
        assertEquals(evening.plusDays(1).withHour(7), Parsing.nextOccurrence(ClockTime(7, 0, false), evening))
        assertEquals(evening.withHour(21), Parsing.nextOccurrence(ClockTime(9, 0, false), evening))
        assertEquals(evening.plusDays(1).withHour(19), Parsing.nextOccurrence(ClockTime(19, 0, true), evening))
    }

    @Test fun durations() {
        assertEquals(Duration.ofMinutes(5), Parsing.duration("5 minutes"))
        assertEquals(Duration.ofMinutes(10), Parsing.duration("ten minutes"))
        assertEquals(Duration.ofMinutes(25), Parsing.duration("twenty five minutes"))
        assertEquals(Duration.ofMinutes(30), Parsing.duration("half an hour"))
        assertEquals(Duration.ofMinutes(90), Parsing.duration("an hour and a half"))
        assertEquals(Duration.ofMinutes(90), Parsing.duration("1 hour 30 minutes"))
        assertEquals(Duration.ofSeconds(90), Parsing.duration("ninety seconds"))
        assertEquals(Duration.ofMinutes(2), Parsing.duration("two minute"))
        assertNull(Parsing.duration("a while"))
    }

    @Test fun spokenForms() {
        assertEquals("7:05 AM", Parsing.spoken(LocalTime.of(7, 5)))
        assertEquals("12:00 PM", Parsing.spoken(LocalTime.NOON))
        assertEquals("1 hour and 30 minutes", Parsing.spoken(Duration.ofMinutes(90)))
        assertEquals("5 minutes", Parsing.spoken(Duration.ofMinutes(5)))
    }

    @Test fun events() {
        val e = Parsing.event("dentist tomorrow at 5 pm", evening)
        assertEquals("dentist", e.title)
        assertEquals(LocalDateTime.of(2026, 10, 30, 17, 0), e.start)

        val f = Parsing.event("lunch with 2 friends on saturday at 1", evening)
        assertEquals("lunch with 2 friends", f.title)
        assertEquals(LocalDateTime.of(2026, 10, 31, 13, 0), f.start) // bare 1 → 1 PM

        val g = Parsing.event("team standup", evening)
        assertEquals("team standup", g.title)
        assertNull(g.start)
    }
}
