// Tests for Deliberate's trips: trip names from places and flights, the travel chip's words and set_trip's checks
package io.github.adenkushnir.datebook.deliberate
import io.github.adenkushnir.datebook.places.TRAVEL_BIKE
import io.github.adenkushnir.datebook.places.TRAVEL_DRIVE
import io.github.adenkushnir.datebook.places.TRAVEL_UBER
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

// Checks how Deliberate's planned trips are named and shown
class DeliberateTripsTest {
    private val zone = ZoneId.of("America/New_York")

    // A trip is named after the town in its address, else the place, else the plan's title
    @Test
    fun namesTripsByTown() {
        assertEquals("Hoboken", tripName("Hoboken Fencing Club, 12 Main St, Hoboken, NJ 07030, USA", "Fencing"))
        assertEquals("Princeton", tripName("Nassau St, Princeton, NJ", "Lunch"))
        assertEquals("Newark Airport", tripName("Newark Airport, Terminal B", "Pick up Alex"))
        assertEquals("Grandma's", tripName("", "Grandma's"))
    }

    // A flight's trip is the city it lands in, else the airport code in its title, else its place
    @Test
    fun namesFlightTrips() {
        assertEquals("Boston", flightTripName("Boston", "Flight B6 1234 EWR → BOS", ""))
        assertEquals("BOS", flightTripName("", "Flight B6 1234 EWR → BOS", ""))
        assertEquals("Orlando", flightTripName("", "Flight to Disney", "Orlando, FL"))
    }

    // The chip says how, then when to leave or, for an Uber, when to order it
    @Test
    fun writesTravelChips() {
        val at = ZonedDateTime.of(2026, 12, 12, 8, 41, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("NJ Transit train · leave 8:41 AM", travelChip("NJ Transit train", at, false, zone))
        assertEquals("Uber · order at 8:41 AM", travelChip("Uber", at, true, zone))
        assertEquals("Drive", travelChip("Drive", null, false, zone))
    }

    // Each travel mode has its own words
    @Test
    fun namesModes() {
        assertEquals("Uber", modeWords(TRAVEL_UBER))
        assertEquals("Bike", modeWords(TRAVEL_BIKE))
        assertEquals("Drive", modeWords(TRAVEL_DRIVE))
    }

    // set_trip needs a plan and on or off
    @Test
    fun checksSetTrip() {
        assertNull(problemWith(Change(ACT_SET_TRIP, id = 7, value = "off")))
        assertNull(problemWith(Change(ACT_SET_TRIP, id = 7, value = "on")))
        assertNotNull(problemWith(Change(ACT_SET_TRIP, value = "off")))
        assertNotNull(problemWith(Change(ACT_SET_TRIP, id = 7, value = "maybe")))
    }
}
