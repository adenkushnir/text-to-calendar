// Tests for the widgets' look worked out without drawing: layouts by size, train lines, the lights' colour bar and
// how Nestor's lights read
package io.github.adenkushnir.datebook.widgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Checks the widgets' look
class WidgetLookTest {
    // Nestor's lights_status answer with the living room on in orange and the wall off
    private val status = """{"moods": ["Movie Time"], "lights": [
        {"group": "living room", "model": "H6008", "mood": "", "on": true, "brightness": 70, "white_kelvin": 0,
         "color": "#ff8a33"},
        {"group": "living room", "model": "H6008", "mood": "", "on": false},
        {"group": "wall", "model": "H619A", "mood": "", "on": false}]}"""

    // One row high is a strip, two cells wide is small, three rows high is big, and the rest is the usual
    @Test
    fun shapes() {
        assertEquals(WidgetShape.STRIP, shapeFor(300f, 80f))
        assertEquals(WidgetShape.SMALL, shapeFor(180f, 180f))
        assertEquals(WidgetShape.WIDE, shapeFor(320f, 180f))
        assertEquals(WidgetShape.BIG, shapeFor(320f, 300f))
    }

    // Train lines split into time, track and status, and read as on time, late, cancelled or gone
    @Test
    fun trainLines() {
        assertEquals(TrainParts("5:12 PM", "Track 2", "On time", TrainKind.ON_TIME),
            trainParts("5:12 PM · Track 2 · On time"))
        assertEquals(TrainParts("5:42 PM", "", "3 min late", TrainKind.LATE), trainParts("5:42 PM · 3 min late"))
        assertEquals(TrainKind.CANCELLED, trainParts("6:02 PM · Cancelled").kind)
        assertEquals(TrainKind.LEFT, trainParts("4:42 PM · Track 1 · Departed").kind)
        assertEquals("4 late", shortStatus("4 min late"))
        assertEquals("8:05", shortTime("8:05 PM"))
    }

    // Station names shorten to initials, keeping the last word of longer ones
    @Test
    fun shortStations() {
        assertEquals("NB", shortStation("New Brunswick"))
        assertEquals("NY Penn", shortStation("New York Penn Station"))
        assertEquals("Princeton", shortStation("Princeton"))
    }

    // Due soon or late chips are urgent; days away aren't
    @Test
    fun urgentChips() {
        assertTrue(isUrgentChip("Late"))
        assertTrue(isUrgentChip("Tomorrow"))
        assertFalse(isUrgentChip("in 6 days"))
    }

    // The bar starts warm white, ends red, and its spots map back to themselves
    @Test
    fun colourBar() {
        assertEquals(argb(255, 194, 122), colourAt(0))
        assertEquals(argb(244, 248, 255), colourAt(WHITES_END))
        assertEquals(argb(255, 51, 51), colourAt(100))
        assertEquals(WARM_KELVIN, kelvinAt(0))
        assertEquals(DAYLIGHT_KELVIN, kelvinAt(WHITES_END))
        assertEquals(0, kelvinAt(40))
        assertEquals(0, positionOf("", WARM_KELVIN))
        assertEquals(WHITES_END, positionOf("", DAYLIGHT_KELVIN))

        // Each colour spot goes to Nestor as a colour and reads back at the same spot
        for (spot in listOf(22, 47, 62, 77, 97)) {
            assertEquals(spot, positionOf(hexOf(colourAt(spot)), 0))
        }
        assertEquals("Warm white", colourName(2))
        assertEquals("Daylight", colourName(12))
        assertEquals("Orange", colourName(23))
        assertEquals("Blue", colourName(72))
    }

    // Groups come in order, on when any light is, with the lit light's brightness and colour
    @Test
    fun groups() {
        val groups = lightGroups(status)
        assertEquals(listOf("living room", "wall"), groups.map { it.key })
        assertTrue(groups[0].on)
        assertEquals(70, groups[0].level)
        assertEquals("Orange · 70%", groupStatus(groups[0]))
        assertEquals(LightGroup("wall", false, 50, WHITES_END / 2), groups[1])
        assertEquals("Off", groupStatus(groups[1]))
        assertEquals("Living room", groupLabel("living room"))
        assertEquals(emptyList<LightGroup>(), lightGroups("not json"))
    }

    // Moods that ask for colours get the group's colour; others go as they are
    @Test
    fun moods() {
        val moods = lightMoods("""[{"name": "Movie Time", "colors": "asked each time", "effect": "breathe"},
            {"name": "Calm", "colors": ["#3366ff"], "effect": "", "speed": 2}]""")
        assertEquals(listOf(LightMood("Movie Time", true), LightMood("Calm", false)), moods)
        assertEquals(mapOf("name" to "Movie Time", "lights" to "wall", "colors" to listOf(hexOf(colourAt(23)))),
            moodInput(moods[0], "wall", 23))
        assertEquals(emptyList<String>(), moodInput(moods[1], "wall", 23)["colors"])
    }

    // A white spot sends a temperature, a colour spot sends the colour
    @Test
    fun colourInputs() {
        assertEquals(setLightsInput("wall", "on", "", WARM_KELVIN), colourInput("wall", 0))
        assertEquals(setLightsInput("wall", "on", hexOf(colourAt(50))), colourInput("wall", 50))
        assertEquals(mapOf("lights" to ALL_LIGHTS, "power" to "off", "color" to "", "white_kelvin" to 0,
            "brightness" to 0), setLightsInput(ALL_LIGHTS, "off"))
    }

    // The card sits where the widget really shows: shrunk on Samsung, as given elsewhere, never past the screen
    @Test
    fun cardFitsTheScreen() {
        assertEquals(CardSpot(94f, 2159f, 1254f, 303f), cardSpot(94, 2159, 1505, 364, 0.8333f, 1440, 42f).let {
            CardSpot(it.left, it.top, Math.round(it.width).toFloat(), Math.round(it.height).toFloat())
        })
        assertEquals(CardSpot(50f, 966f, 981f, 261f), cardSpot(50, 966, 981, 261, 1f, 1080, 32f))
        val unknown = cardSpot(94, 2159, 1504, 363, 1f, 1440, 42f)
        assertEquals(94f, unknown.left)
        assertEquals(1440f - 94f * 2, unknown.width)
    }
}
