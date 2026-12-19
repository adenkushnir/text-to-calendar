// Compares a suggested plan with what's already on your calendar: clashes (overlapping timed events) and duplicates
// (the same plan already added)
package io.github.adenkushnir.datebook.calendar
import io.github.adenkushnir.datebook.flights.isFlightTitle
import io.github.adenkushnir.datebook.pipeline.Event
import io.github.adenkushnir.datebook.pipeline.eventTimes
import io.github.adenkushnir.datebook.pipeline.parseLocal
import io.github.adenkushnir.datebook.pipeline.zoneOf
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val SMALL_WORDS = setOf("the", "and", "with", "for", "our", "at", "in", "on", "to", "of", "a", "an",
    "birthday", "bday", "anniversary")
private val FLIGHT_NUMBER = Regex("\\b([A-Z][A-Z0-9]|[0-9][A-Z]) ?([0-9]{1,4})\\b")  // like UA1525 or UA 1525
const val JOURNEY_FLIGHT_MILLIS = 4L * 60 * 60 * 1000  // a journey to a flight gets there up to 4 h before

// Return the timed calendar events that overlap a plan; all-day plans and all-day events never clash
fun clashesFor(event: Event, existing: List<CalendarEvent>): List<CalendarEvent> {
    // All-day plans don't clash with anything
    if (event.allDay) {
        return emptyList()
    }
    val (begin, end) = eventTimes(event)
    return existing.filter { !it.allDay && it.begin < end && begin < it.end }
}

// Return true if the plan already looks to be on the calendar: the same start (or the same day for all-day plans)
// and a similar title; an all-day flight plan (an email with no time) also matches that flight at its time that day
fun alreadyOnCalendar(event: Event, existing: List<CalendarEvent>): Boolean {
    // All-day plans match all-day events on the same date (all-day events are stored at midnight UTC)
    if (event.allDay) {
        val day = parseLocal(event.start).toLocalDate()
        val zone = zoneOf(event.phoneTimezone) ?: ZoneId.systemDefault()
        val isFlight = event.flight.isNotBlank() || isFlightWords(event.title)
        return existing.any {
            it.allDay && Instant.ofEpochMilli(it.begin).atZone(ZoneOffset.UTC).toLocalDate() == day &&
                similarTitles(it.title, event.title)
        } || isFlight && existing.any {
            !it.allDay && Instant.ofEpochMilli(it.begin).atZone(zone).toLocalDate() == day &&
                sameFlight(it.title, "${event.title} ${event.flight}")
        }
    }
    val (begin, _) = eventTimes(event)
    return existing.any { !it.allDay && it.begin == begin && similarTitles(it.title, event.title) }
}

// Return true if two titles are the same flight: the same flight number when both have one, else both say "flight"
// and share another real word, like "Flight to Chicago" and "Flight to Chicago, UA 1525"
fun sameFlight(first: String, second: String): Boolean {
    val firstNumbers = flightNumbers(first)
    val secondNumbers = flightNumbers(second)

    // Two flight numbers settle it
    if (firstNumbers.isNotEmpty() && secondNumbers.isNotEmpty()) {
        return firstNumbers.intersect(secondNumbers).isNotEmpty()
    }
    return isFlightWords(first) && isFlightWords(second) &&
        (titleWords(first) - "flight").intersect(titleWords(second) - "flight").isNotEmpty()
}

// The timed calendar event a journey that gets you there at arriveAt is for: the same flight, leaving 0 to 4 hours
// after you arrive (null when there's none, or the journey isn't to a flight)
fun flightForJourney(title: String, arriveAt: Long, existing: List<CalendarEvent>): CalendarEvent? {
    // Only journeys to a flight
    if (!isFlightWords(title) && flightNumbers(title).isEmpty()) {
        return null
    }
    return existing.filter {
        !it.allDay && it.begin >= arriveAt && it.begin <= arriveAt + JOURNEY_FLIGHT_MILLIS && sameFlight(it.title, title)
    }.minByOrNull { it.begin }
}

// The title for a journey saved as its own event: one named like a flight ("Flight UA1525 to Chicago") gets "To the
// airport · " in front, since its start is when you get there, and Datebook would take it for the flight leaving then
fun journeyTitle(title: String): String {
    return if (isFlightTitle(title)) "To the airport · $title" else title
}

// Return true if a title says it's a flight
private fun isFlightWords(title: String): Boolean {
    return "flight" in titleWords(title)
}

// The flight numbers in a title, like UA1525 from "Flight to Chicago, UA 1525" (written without the space)
private fun flightNumbers(title: String): Set<String> {
    return FLIGHT_NUMBER.findAll(title).map { it.groupValues[1] + it.groupValues[2] }.toSet()
}

// Return true if two titles share a real word, like "Soccer scrimmage" and "Scrimmage at the park"
fun similarTitles(first: String, second: String): Boolean {
    return titleWords(first).intersect(titleWords(second)).isNotEmpty()
}

// The words of a title that say what it is: lowercase, without "'s", small words like "the", or words like "birthday"
// that many titles share (so "Mom's birthday" and "Sam's birthday" don't match)
private fun titleWords(title: String): Set<String> {
    val words = title.lowercase().replace("'s", "").split(Regex("[^a-z0-9]+"))
    return words.filter { it.length >= 3 && it !in SMALL_WORDS }.toSet()
}

// The clash warning for a prompt, like "You already have Practice 6:00 PM–8:00 PM" (empty when nothing clashes)
fun clashText(clashes: List<CalendarEvent>, phoneZone: String): String {
    val first = clashes.firstOrNull() ?: return ""  // nothing clashes
    val zone = zoneOf(phoneZone) ?: ZoneId.systemDefault()
    val begin = Instant.ofEpochMilli(first.begin).atZone(zone).format(CLOCK)
    val end = Instant.ofEpochMilli(first.end).atZone(zone).format(CLOCK)
    val more = if (clashes.size > 1) " and ${clashes.size - 1} more" else ""  // only when several clash
    return "You already have ${first.title.ifBlank { "an event" }} $begin–$end$more"
}
