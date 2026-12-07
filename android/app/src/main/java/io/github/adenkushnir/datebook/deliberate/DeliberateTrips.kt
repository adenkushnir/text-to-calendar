// Trips planned in Deliberate: a plan whose way of getting there Deliberate planned (a travel mode, a train or a
// flight) joins the Lists tab's Trips, named after its town, unless you told Deliberate it isn't a trip
package io.github.adenkushnir.datebook.deliberate
import android.content.Context
import io.github.adenkushnir.datebook.AppGraph
import io.github.adenkushnir.datebook.calendar.CalendarEvent
import io.github.adenkushnir.datebook.data.DatebookDao
import io.github.adenkushnir.datebook.data.Suggestion
import io.github.adenkushnir.datebook.flights.FlightStore
import io.github.adenkushnir.datebook.leaveby.LeaveByStore
import io.github.adenkushnir.datebook.leaveby.NETWORK_NONE
import io.github.adenkushnir.datebook.leaveby.eventKey
import io.github.adenkushnir.datebook.leaveby.leavePlan
import io.github.adenkushnir.datebook.pipeline.DELIBERATE_APP
import io.github.adenkushnir.datebook.pipeline.eventTimes
import io.github.adenkushnir.datebook.places.TRAVEL_BIKE
import io.github.adenkushnir.datebook.places.TRAVEL_BUS
import io.github.adenkushnir.datebook.places.TRAVEL_TRANSIT
import io.github.adenkushnir.datebook.places.TRAVEL_UBER
import io.github.adenkushnir.datebook.places.TRAVEL_WALK
import io.github.adenkushnir.datebook.places.travelMode
import io.github.adenkushnir.datebook.trains.TrainStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
private val STATE_PART = Regex("^[A-Z]{2}( \\d{5}(-\\d{4})?)?$")  // "NJ" or "NJ 07030": the part after the town
private val COUNTRY_PARTS = setOf("USA", "US", "United States")
private val TRIP_CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

// Remembers the plans you said aren't trips, so they stay out of Trips
class TripChoices(context: Context) {
    private val prefs = context.getSharedPreferences("datebook-trips", Context.MODE_PRIVATE)

    // Return true when you said a plan isn't a trip
    fun isOut(id: Long): Boolean {
        return prefs.getBoolean("out:$id", false)
    }

    // Keep a plan out of Trips, or let it back in
    fun setOut(id: Long, out: Boolean) {
        // Remember it, or forget it
        if (out) {
            prefs.edit().putBoolean("out:$id", true).apply()
        } else {
            prefs.edit().remove("out:$id").apply()
        }
    }
}

// A trip's name from where a plan is: the town of its address ("Hoboken Fencing Club, 12 Main St, Hoboken, NJ 07030,
// USA" is Hoboken), else the place up to its first comma, else the plan's title
fun tripName(location: String, title: String): String {
    val parts = location.split(",").map { it.trim() }.filter { it.isNotBlank() && it !in COUNTRY_PARTS }
    val state = parts.indexOfLast { STATE_PART.matches(it) }

    // The part before the state is the town
    if (state > 0) {
        return parts[state - 1]
    }
    return parts.firstOrNull() ?: title.trim()
}

// A flight's trip name: the city it lands in when known, else the airport code at the end of its title
// ("Flight B6 1234 EWR → BOS" is BOS), else its place
fun flightTripName(toCity: String, title: String, location: String): String {
    val code = title.substringAfter("→", "").trim()
    return toCity.trim().ifBlank { code }.ifBlank { tripName(location, title) }
}

// The key a plan's travel choices are kept under (its start and title), the same one Deliberate and the card use
fun travelKey(plan: Suggestion): String {
    return eventKey(plan.title, eventTimes(plan.toEvent()).first)
}

// True when how you get to a plan is planned: it's a flight, or it has a travel mode or a train of its own
fun travelPlanned(plan: Suggestion, leaveBy: LeaveByStore, trains: TrainStore): Boolean {
    val key = travelKey(plan)
    return plan.flight.isNotBlank() || leaveBy.mode(key) != null || trains.pick(key) != null
}

// A travel mode as the Trips tab says it
fun modeWords(mode: String): String {
    // Name each mode
    return when (travelMode(mode).id) {
        TRAVEL_TRANSIT -> "Transit"
        TRAVEL_WALK -> "Walk"
        TRAVEL_BIKE -> "Bike"
        TRAVEL_BUS -> "Campus bus"
        TRAVEL_UBER -> "Uber"
        else -> "Drive"
    }
}

// The words on a trip plan's travel chip: how you get there, then when to leave ("NJ Transit train · leave 8:41 AM")
// or, for an Uber, when to order it ("Uber · order at 3:20 PM"); the way alone until its time is worked out
fun travelChip(how: String, at: Long?, order: Boolean, zone: ZoneId): String {
    // The way alone without a time
    if (at == null) {
        return how
    }
    val clock = Instant.ofEpochMilli(at).atZone(zone).format(TRIP_CLOCK)
    return if (order) "$how · order at $clock" else "$how · leave $clock"
}

// The chip under each trip plan with travel of its own (not flights or bookings), from the travel times the leave-by
// alerts already worked out (nothing is looked up): its picked train, else its own mode
suspend fun tripTravelLines(context: Context, plans: List<Suggestion>, zone: ZoneId = ZoneId.systemDefault()):
    Map<Long, String> {
    val leaveBy = LeaveByStore(context)
    val trains = TrainStore(context)
    val rules = AppGraph.get(context).deliberateDao.rules()
    val lines = mutableMapOf<Long, String>()

    // Each plan's own way there
    for (plan in plans) {
        val key = travelKey(plan)
        val pick = trains.pick(key)
        val mode = leaveBy.mode(key)

        // Skip flights and plans whose way there isn't planned (bookings)
        if (plan.flight.isNotBlank() || (mode == null && pick == null)) {
            continue
        }
        val event = plan.toEvent()
        val (begin, end) = eventTimes(event)
        val calendarEvent = CalendarEvent(0, 0, plan.title, begin, end, event.allDay, plan.location)
        val effects = effectsFor(rules, plan.title, plan.location)
        val leave = if (event.allDay) null
            else runCatching { leavePlan(context, calendarEvent, effects, NETWORK_NONE) }.getOrNull()

        // By train when its train still gets you there, else by Uber, else by the plan's own mode
        lines[plan.id] = when {
            leave?.train != null -> travelChip("NJ Transit train", leave.leaveAt, false, zone)
            leave != null && leave.tripMode == TRAVEL_UBER -> travelChip("Uber", leave.alertAt, true, zone)
            leave != null -> travelChip(modeWords(leave.tripMode), leave.leaveAt, false, zone)
            pick != null -> "NJ Transit train · departs " + Instant.ofEpochMilli(pick.departs).atZone(zone)
                .format(TRIP_CLOCK)
            else -> modeWords(mode ?: TRAVEL_TRANSIT)
        }
    }
    return lines
}

// Put upcoming plans made in Deliberate into Trips when their travel is planned and they aren't in a trip yet (plans
// made before Deliberate did this, or whose travel was picked later on their card); returns how many joined
suspend fun markDeliberateTrips(context: Context, dao: DatebookDao, today: LocalDate = LocalDate.now()): Int {
    val leaveBy = LeaveByStore(context)
    val trains = TrainStore(context)
    val flights = FlightStore(context)
    val choices = TripChoices(context)
    val day = today.toString()
    var joined = 0

    // Each plan of Deliberate's that's still to come and not in a trip yet
    for (plan in dao.allSuggestions()) {
        val upcoming = plan.start.take(10) >= day || plan.end.take(10) >= day

        // Skip other plans, move and cancel prompts, ignored ones and ones you took out
        if (plan.app != DELIBERATE_APP || plan.trip.isNotBlank() || plan.change.isNotBlank() || !upcoming ||
            plan.status == Suggestion.STATUS_IGNORED || choices.isOut(plan.id) ||
            !travelPlanned(plan, leaveBy, trains)) {
            continue
        }
        val name = if (plan.flight.isNotBlank()) {
            flightTripName(flights.leg(plan.flight, plan.start), plan.title, plan.location)
        } else {
            tripName(plan.location, plan.title)
        }
        dao.updateSuggestion(plan.copy(trip = name))
        joined++
    }
    return joined
}
