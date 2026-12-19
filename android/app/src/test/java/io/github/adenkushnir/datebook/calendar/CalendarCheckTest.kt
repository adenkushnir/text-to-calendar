// Tests for comparing a plan with the calendar: clashes, plans already added, similar titles and the warning text
package io.github.adenkushnir.datebook.calendar
import io.github.adenkushnir.datebook.pipeline.Event
import io.github.adenkushnir.datebook.pipeline.toMillis
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Checks which calendar events clash with or match a suggested plan
class CalendarCheckTest {
    private val newYork = "America/New_York"
    private val zone = ZoneId.of(newYork)
    private val dinner = Event("Dinner with Sam", "2037-11-13T19:00", phoneTimezone = newYork)
    private val practice = timed("Practice", "2037-11-13T18:00", "2037-11-13T20:00")
    private val holiday = CalendarEvent(9, 1, "Day off", midnightUtc("2037-11-13"), midnightUtc("2037-11-14"), true)

    // A timed calendar event from start to end in New York time
    private fun timed(title: String, start: String, end: String): CalendarEvent {
        return CalendarEvent(1, 1, title, toMillis(start, zone), toMillis(end, zone), false)
    }

    // Midnight UTC on a date, where Android keeps all-day events
    private fun midnightUtc(date: String): Long {
        return LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    // Overlapping timed events clash; all-day events and events that end before the plan don't
    @Test
    fun clashes() {
        val earlier = timed("Lunch", "2037-11-13T12:00", "2037-11-13T13:00")
        assertEquals(listOf(practice), clashesFor(dinner, listOf(practice, holiday, earlier)))
        val birthday = Event("Sam's birthday", "2037-11-13", allDay = true, phoneTimezone = newYork)
        assertTrue(clashesFor(birthday, listOf(practice)).isEmpty())
    }

    // The warning names the first clash with its times, and counts the rest
    @Test
    fun warningText() {
        assertEquals("You already have Practice 6:00 PM–8:00 PM", clashText(listOf(practice), newYork))
        assertEquals("You already have Practice 6:00 PM–8:00 PM and 1 more",
            clashText(listOf(practice, practice), newYork))
        assertEquals("", clashText(emptyList(), newYork))
    }

    // A plan at the same time with a similar title is already on the calendar
    @Test
    fun alreadyAdded() {
        val onCalendar = timed("Dinner at Luigi's", "2037-11-13T19:00", "2037-11-13T21:00")
        assertTrue(alreadyOnCalendar(dinner, listOf(onCalendar)))
        assertFalse(alreadyOnCalendar(dinner, listOf(practice)))
        val later = timed("Dinner", "2037-11-13T20:00", "2037-11-13T21:00")
        assertFalse(alreadyOnCalendar(dinner, listOf(later)))
    }

    // An all-day plan matches an all-day event on the same date
    @Test
    fun birthdayAlreadyAdded() {
        val birthday = Event("Sam's birthday", "2037-11-13", allDay = true, phoneTimezone = newYork)
        val onCalendar = CalendarEvent(5, 2, "Sam Lee's Birthday", midnightUtc("2037-11-13"),
            midnightUtc("2037-11-14"), true)
        assertTrue(alreadyOnCalendar(birthday, listOf(onCalendar)))
        assertFalse(alreadyOnCalendar(birthday.copy(start = "2037-11-14"), listOf(onCalendar)))
    }

    // An all-day flight plan (an email with no time) matches that flight at its time on the same day, not other events
    @Test
    fun allDayFlightAlreadyAdded() {
        val email = Event("Flight to Chicago", "2037-11-13", allDay = true, phoneTimezone = newYork)
        val flight = timed("Flight to Chicago, UA 1525", "2037-11-13T10:00", "2037-11-13T12:50")
        assertTrue(alreadyOnCalendar(email, listOf(flight)))
        assertTrue(alreadyOnCalendar(email.copy(title = "United trip", flight = "UA1525"), listOf(flight)))
        assertFalse(alreadyOnCalendar(email.copy(start = "2037-11-14"), listOf(flight)))
        assertFalse(alreadyOnCalendar(email, listOf(timed("Chicago dinner", "2037-11-13T19:00", "2037-11-13T20:00"))))
        val party = Event("Party in Chicago", "2037-11-13", allDay = true, phoneTimezone = newYork)
        assertFalse(alreadyOnCalendar(party, listOf(flight)))
    }

    // Flights match by number when both titles have one, else by "flight" and another shared word
    @Test
    fun flights() {
        assertTrue(sameFlight("Flight UA1525 EWR → ORD", "Flight to Chicago, UA 1525"))
        assertFalse(sameFlight("Flight UA1525 EWR → ORD", "Flight UA1526 ORD → EWR"))
        assertTrue(sameFlight("Flight to Chicago", "Flight UA1525 to Chicago"))
        assertFalse(sameFlight("Flight to Chicago", "Flight to Boston"))
        assertFalse(sameFlight("Trip to Chicago", "Chicago dinner"))
    }

    // A journey to a flight finds that flight leaving up to 4 hours after it gets you there
    @Test
    fun journeyToFlight() {
        val arrive = toMillis("2037-11-13T08:37", zone)
        val flight = timed("Flight to Chicago, UA 1525", "2037-11-13T10:00", "2037-11-13T12:50")
        assertEquals(flight, flightForJourney("Flight UA1525 to Chicago", arrive, listOf(practice, flight)))
        val late = timed("Flight to Chicago, UA 1525", "2037-11-13T13:00", "2037-11-13T15:50")
        assertEquals(null, flightForJourney("Flight UA1525 to Chicago", arrive, listOf(late)))
        assertEquals(null, flightForJourney("Flight UA1525 to Chicago", toMillis("2037-11-13T10:30", zone),
            listOf(flight)))
        assertEquals(null, flightForJourney("Dinner with Sam", arrive, listOf(flight)))
    }

    // A journey saved as its own event isn't named like the flight it goes to, so it isn't taken for that flight
    @Test
    fun journeyTitles() {
        assertEquals("To the airport · Flight UA1525 to Chicago", journeyTitle("Flight UA1525 to Chicago"))
        assertEquals("Dinner with Sam", journeyTitle("Dinner with Sam"))
        assertEquals("Flight to Chicago", journeyTitle("Flight to Chicago"))
    }

    // Titles are similar when they share a real word, ignoring case, "'s" and small words
    @Test
    fun titles() {
        assertTrue(similarTitles("Soccer scrimmage", "Scrimmage at the park"))
        assertTrue(similarTitles("Jake's birthday", "JAKE"))
        assertFalse(similarTitles("Dinner with Sam", "Practice"))
        assertFalse(similarTitles("Mom's birthday", "Sam's birthday"))
    }
}
