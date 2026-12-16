// Tests for the Daily briefing worked out without Samsung Health or the network: score words and John's moods, the
// rings, today's plans, the plain summary, what Claude is told, when a new summary is written, John's pictures, and
// reading the weather service's alerts
package io.github.adenkushnir.datebook.briefing
import io.github.adenkushnir.datebook.calendar.CalendarEvent
import io.github.adenkushnir.datebook.health.HealthState
import io.github.adenkushnir.datebook.health.HealthToday
import io.github.adenkushnir.datebook.health.Mood
import io.github.adenkushnir.datebook.health.NightSleep
import io.github.adenkushnir.datebook.health.asleepText
import io.github.adenkushnir.datebook.health.moodFor
import io.github.adenkushnir.datebook.health.sleepWord
import io.github.adenkushnir.datebook.scenery.Light
import io.github.adenkushnir.datebook.weather.alertText
import io.github.adenkushnir.datebook.weather.alertsUrl
import io.github.adenkushnir.datebook.weather.parseAlerts
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Checks the Daily briefing
class BriefingTest {
    private val zone = ZoneId.of("America/New_York")
    private val morning = ZonedDateTime.of(2026, 12, 14, 7, 42, 0, 0, zone)
    private val night = NightSleep(81, LocalTime.of(23, 27), LocalTime.of(9, 35), Duration.ofMinutes(608))
    private val health = HealthToday(HealthState.CONNECTED, night, 79, 360)

    // A timed event on the test day
    private fun event(title: String, hour: Int, minute: Int = 0): CalendarEvent {
        val begin = morning.withHour(hour).withMinute(minute).toInstant().toEpochMilli()
        return CalendarEvent(1, 1, title, begin, begin + 3_600_000, false)
    }

    // Energy scores fall into John's five moods, and sleep scores into Samsung Health's words
    @Test
    fun scoresInWords() {
        assertEquals(Mood.GREAT, moodFor(88))
        assertEquals(Mood.GOOD, moodFor(79))
        assertEquals(Mood.GOOD, moodFor(70))
        assertEquals(Mood.OK, moodFor(62))
        assertEquals(Mood.LOW, moodFor(41))
        assertEquals(Mood.NONE, moodFor(null))
        assertEquals("Excellent", sleepWord(92))
        assertEquals("Good", sleepWord(81))
        assertEquals("Fair", sleepWord(55))
        assertEquals("Low", sleepWord(30))
        assertEquals("Not in yet", sleepWord(null))
        assertEquals("10h 8m asleep", asleepText(Duration.ofMinutes(608)))
        assertEquals("–", asleepText(null))
    }

    // Rings fill by share, never past full, and stay empty without a value
    @Test
    fun rings() {
        assertEquals(0.81f, ringShare(81, 100), 0.001f)
        assertEquals(0.036f, ringShare(360L, 10_000), 0.001f)
        assertEquals(1f, ringShare(12_000L, 10_000), 0.001f)
        assertEquals(0f, ringShare(null, 100), 0.001f)
        assertEquals(0f, ringShare(50, 0), 0.001f)
    }

    // Plans come all-day first, then by time, at most 4
    @Test
    fun plans() {
        val allDay = CalendarEvent(9, 1, "Day off", morning.toLocalDate().atStartOfDay(ZoneId.of("UTC")).toInstant()
            .toEpochMilli(), 0, true)
        val plans = briefingPlans(listOf(event("Fencing practice", 18, 30), event("Dentist", 14), allDay,
            event("Lunch", 12), event("Call Mom", 20)), zone)
        assertEquals(listOf("All day", "12:00 PM", "2:00 PM", "6:30 PM"), plans.map { it.time })
        assertEquals("Day off", plans.first().title)
    }

    // Datebook's own line has the scores, the alert over the forecast, and the first plan
    @Test
    fun plainLine() {
        val plans = briefingPlans(listOf(event("Dentist", 14)), zone)
        assertEquals("Sleep 81, energy 79. Gale Warning until 6 PM. Dentist at 2:00 PM.",
            plainSummary(health, "Gale Warning until 6 PM", "High 52°", plans))
        assertEquals("Energy 79. High 52°. Nothing planned today.",
            plainSummary(health.copy(sleep = null), null, "High 52°", emptyList()))
        assertEquals("Nothing planned today.", plainSummary(HealthToday(HealthState.NOT_ALLOWED), null, null, emptyList()))
    }

    // Claude is told the scores, the weather, the alert and the plans, inside one tag
    @Test
    fun prompt() {
        val prompt = summaryPrompt(health, 47, "High 52° · Low 41°", "Gale Warning until 6 PM",
            briefingPlans(listOf(event("Dentist", 14)), zone))
        assertTrue(prompt.startsWith("<briefing>") && prompt.endsWith("</briefing>"))
        assertTrue(prompt.contains("Sleep score: 81 out of 100"))
        assertTrue(prompt.contains("Energy score: 79 out of 100 (Good)"))
        assertTrue(prompt.contains("Weather: 47° · High 52° · Low 41°"))
        assertTrue(prompt.contains("Weather alert: Gale Warning until 6 PM"))
        assertTrue(prompt.contains("Today: 2:00 PM Dentist"))
        assertTrue(summaryPrompt(HealthToday(HealthState.NO_SDK), null, null, null, emptyList())
            .contains("Sleep score: not in"))
    }

    // A new summary is written once the night's sleep comes in, when an alert starts, and each new day; not when
    // only the alert's end time moves
    @Test
    fun whenToWriteAgain() {
        val day = LocalDate.of(2026, 12, 14)
        val waiting = summaryKey(day, health.copy(sleep = null), null)
        val slept = summaryKey(day, health, null)
        assertNotEquals(waiting, slept)
        assertNotEquals(slept, summaryKey(day, health, "Gale Warning until 6 PM"))
        assertEquals(summaryKey(day, health, "Gale Warning until 6 PM"), summaryKey(day, health, "Gale Warning until 9 PM"))
        assertNotEquals(slept, summaryKey(day.plusDays(1), health, null))
        assertEquals(summaryKey(day, HealthToday(HealthState.NOT_ALLOWED), null),
            summaryKey(day, HealthToday(HealthState.NOT_ALLOWED), null))
    }

    // Every mood has a picture for every light, all different
    @Test
    fun johnsPictures() {
        val pictures = Mood.entries.flatMap { mood -> Light.entries.map { johnPicture(mood, it) } }
        assertEquals(30, pictures.toSet().size)
        assertTrue(johnSpot(Mood.NONE).across < 0.3f)
    }

    // The weather service's alerts read most serious first, ended ones aside, and say when they end
    @Test
    fun weatherAlerts() {
        val reply = """{"features": [
            {"properties": {"event": "Wind Advisory", "severity": "Moderate", "ends": "2026-12-14T15:00:00-05:00"}},
            {"properties": {"event": "Gale Warning", "severity": "Severe", "ends": null,
             "expires": "2026-12-15T06:00:00-05:00"}},
            {"properties": {"event": "", "severity": "Minor"}}]}"""
        val alerts = parseAlerts(reply, zone)
        assertEquals(listOf("Gale Warning", "Wind Advisory"), alerts.map { it.event })
        assertEquals("Gale Warning until Tue 6 AM", alertText(alerts[0], morning))
        assertEquals("Wind Advisory until 3 PM", alertText(alerts[1], morning))
        assertEquals(emptyList<Any>(), parseAlerts("not json", zone))
        assertEquals("https://api.weather.gov/alerts/active?point=40.35,-74.66", alertsUrl(40.3487, -74.6593))
    }
}
