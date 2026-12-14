// Tests for the Moods list and designer worked out without drawing: reading Nestor's moods and what's playing, the
// widget's ticked moods, colours, the wall animation's tiles, and putting the lights back
package io.github.adenkushnir.datebook.moods
import io.github.adenkushnir.datebook.widgets.ALL_LIGHTS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Checks the moods' logic
class MoodsTest {
    // Nestor's list_moods answer: one plain mood, and one that asks for colours with a wall animation
    private val listed = """[
        {"name": "Lo-fi Last Bus", "colors": ["#ff7a2e", "amber"], "effect": "drift", "speed": "medium",
         "brightness": 85, "saved_colors": ["#ff7a2e", "amber"], "asks_for_colors": false,
         "saved": "2026-12-14T15:20:00"},
        {"name": "Movie Time", "colors": "asked each time", "effect": "breathe", "speed": "slow", "brightness": 40,
         "saved_colors": ["#3040ff"], "asks_for_colors": true, "saved": "2026-12-01T20:00:00",
         "animation": {"pattern": "band", "motion": "bounce"}}]"""

    // Nestor's lights_status answer with Movie Time playing on the wall and the living room on in white
    private val status = """{"moods": [{"mood": {"name": "Movie Time", "colors": ["#3040ff"], "effect": "breathe",
        "speed": "slow", "brightness": 40}, "groups": ["wall"]}], "lights": [
        {"group": "living room", "model": "H6006", "mood": "", "on": true, "brightness": 40, "white_kelvin": 5700,
         "color": ""},
        {"group": "living room", "model": "H6006", "mood": "", "on": true, "brightness": 40, "white_kelvin": 5700,
         "color": ""},
        {"group": "wall", "model": "H618C", "mood": "Movie Time", "segments": 15, "on": true, "brightness": 40,
         "white_kelvin": 0, "color": "#3040ff"}]}"""

    // Saved moods read with their real colours, whether they ask for colours, and their animation
    @Test
    fun readsSavedMoods() {
        val moods = savedMoods(listed)
        assertEquals(listOf("Lo-fi Last Bus", "Movie Time"), moods.map { it.name })
        assertEquals(listOf("#3040ff"), moods[1].colours)
        assertTrue(moods[1].asksColours)
        assertEquals(Pair("band", "bounce"), patternOf(moods[1].animation))
        assertEquals(85, moods[0].brightness)
        assertEquals(emptyList<SavedMood>(), savedMoods("not json"))
    }

    // The mood playing is found by group, and Both takes any
    @Test
    fun readsPlaying() {
        val playing = playingMoods(status)
        assertEquals("Movie Time", playingOn(playing, "wall")?.mood?.name)
        assertNull(playingOn(playing, "living room"))
        assertEquals("Movie Time", playingOn(playing, ALL_LIGHTS)?.mood?.name)
    }

    // The widget shows ticked moods in tick order, skipping deleted ones, or the first saved ones with none ticked
    @Test
    fun widgetMoodsFollowTicks() {
        val saved = listOf("A", "B", "C")
        assertEquals(listOf("C", "A"), widgetMoods(saved, listOf("C", "Gone", "A", "B")))
        assertEquals(listOf("A", "B"), widgetMoods(saved, emptyList()))
        assertEquals(listOf("B"), widgetMoods(saved, listOf("B")))
    }

    // Colour names and hex both read, and anything else is a soft white
    @Test
    fun colours() {
        assertEquals(0xFF9600, colourValue("Amber"))
        assertEquals(0xFF7A2E, colourValue("#ff7a2e"))
        assertEquals(0xDCE6F0, colourValue("sort of blue"))
    }

    // Tiles make Nestor's JSON with a motion only where the pattern has one; layers are custom
    @Test
    fun patternTiles() {
        assertEquals("", animationOf("", ""))
        assertEquals(Pair("band", "bounce"), patternOf(animationOf("band", "")))
        assertEquals(Pair("wave", "back"), patternOf(animationOf("wave", "back")))
        assertEquals(Pair("sparkle", ""), patternOf(animationOf("sparkle", "forward")))
        assertEquals(Pair(CUSTOM_PATTERN, ""), patternOf("""{"layers": [{"pattern": "band"}]}"""))
        assertEquals(Pair("", ""), patternOf(""))
    }

    // Every pattern and effect draws all 15 segments
    @Test
    fun framesHaveEverySegment() {
        val mood = SavedMood("Test", listOf("red", "blue"))

        // Each tile and each effect
        for (tile in PATTERN_TILES) {
            assertEquals(SEGMENTS, stripFrame(mood.copy(animation = animationOf(tile.id, "")), 1.3f).size)
        }
        for (effect in EFFECTS) {
            assertEquals(SEGMENTS, stripFrame(mood.copy(effect = effect), 2.7f).size)
        }
    }

    // How the lights looked is read per group, to put back after the designer
    @Test
    fun lightsBeforeReadsGroups() {
        val before = lightsBefore(status)
        assertEquals(setOf("living room", "wall"), before.groups.keys)
        assertEquals(5700, before.groups.getValue("living room")["white_kelvin"])
        assertEquals("on", before.groups.getValue("living room")["power"])
        assertEquals("Movie Time", before.playing.single().mood.name)
    }

    // A mood goes to preview_mood with its animation and a name even when blank
    @Test
    fun previewInputs() {
        val input = previewInput(SavedMood("", listOf("red")), "wall")
        assertEquals("New mood", input["name"])
        assertEquals("wall", input["lights"])
        assertEquals("", input["animation"])
    }
}
