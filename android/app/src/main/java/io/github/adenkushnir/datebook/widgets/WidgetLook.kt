// The widgets' look worked out without drawing: which layout fits a widget's size, how a train's line splits into
// its parts, the lights widget's colour bar (warm white to daylight, then every hue) and how Nestor's lights read
package io.github.adenkushnir.datebook.widgets
import com.fasterxml.jackson.databind.ObjectMapper
import kotlin.math.abs
import kotlin.math.roundToInt
const val WHITES_END = 15  // the colour bar's first 15% runs from warm white to daylight, the rest through the hues
const val WARM_KELVIN = 2700
const val DAYLIGHT_KELVIN = 6500
const val ALL_LIGHTS = "both lights"  // what Nestor calls every light at once
private const val STRIP_BELOW_DP = 140f  // a widget one row high
private const val SMALL_BELOW_DP = 240f  // a widget two cells wide
const val BIG_FROM_DP = 280f  // a widget three rows high
private val WARM = intArrayOf(255, 194, 122)
private val DAYLIGHT = intArrayOf(244, 248, 255)
private val HUE_NAMES = listOf("Red", "Orange", "Yellow", "Lime", "Green", "Mint", "Aqua", "Sky", "Blue", "Purple",
    "Magenta", "Pink", "Red")
private val MAPPER = ObjectMapper()

// The four layouts a widget has: two cells wide, one row high, the usual 4 by 2, and three rows high
enum class WidgetShape { SMALL, STRIP, WIDE, BIG }

// Which layout fits a widget of this size in dp, checking the tightest side first
fun shapeFor(widthDp: Float, heightDp: Float): WidgetShape {
    // One row high, two cells wide, three rows high, or the usual
    return when {
        heightDp < STRIP_BELOW_DP -> WidgetShape.STRIP
        widthDp < SMALL_BELOW_DP -> WidgetShape.SMALL
        heightDp >= BIG_FROM_DP -> WidgetShape.BIG
        else -> WidgetShape.WIDE
    }
}

// How a train reads on the board
enum class TrainKind { ON_TIME, LATE, CANCELLED, LEFT }

// One train's line in parts: "5:12 PM", "Track 2" (blank until it's known), "On time" and how it reads
data class TrainParts(val time: String, val track: String, val status: String, val kind: TrainKind)

// Split a board line like "5:12 PM · Track 2 · On time" or "4:42 PM · Track 1 · Departed" into its parts
fun trainParts(line: String): TrainParts {
    val parts = line.split(" · ")
    val track = parts.drop(1).firstOrNull { it.startsWith("Track") }.orEmpty()
    val status = parts.drop(1).lastOrNull()?.takeIf { !it.startsWith("Track") }.orEmpty()

    // Cancelled, gone, late or on time
    val kind = when {
        status == "Cancelled" -> TrainKind.CANCELLED
        status == "Departed" -> TrainKind.LEFT
        status.endsWith("late") -> TrainKind.LATE
        else -> TrainKind.ON_TIME
    }
    return TrainParts(parts.first(), track, status, kind)
}

// A status short enough for the small widget: "4 min late" becomes "4 late"
fun shortStatus(status: String): String {
    return status.replace(" min late", " late")
}

// The time without AM or PM, for the small widget: "8:05 PM" becomes "8:05"
fun shortTime(time: String): String {
    return time.removeSuffix(" AM").removeSuffix(" PM")
}

// A station's name short enough for the small widget: "New Brunswick" becomes "NB", "New York Penn Station"
// becomes "NY Penn", one word stays as it is
fun shortStation(name: String): String {
    val words = name.removeSuffix(" Station").split(" ").filter { it.isNotBlank() }

    // One word, two words, or more
    return when {
        words.size <= 1 -> name
        words.size == 2 -> words.joinToString("") { it.take(1).uppercase() }
        else -> words.dropLast(1).joinToString("") { it.take(1).uppercase() } + " " + words.last()
    }
}

// True for a list chip that needs doing soon (shown orange rather than blue)
fun isUrgentChip(chip: String): Boolean {
    return chip in setOf("Overdue", "Late", "Today", "Tomorrow")
}

// The colour (ARGB) at a spot on the colour bar, from 0 to 100
fun colourAt(position: Int): Int {
    val spot = position.coerceIn(0, 100)

    // Whites first: warm white blending to daylight
    if (spot <= WHITES_END) {
        val share = spot / WHITES_END.toFloat()
        val rgb = IntArray(3) { (WARM[it] + (DAYLIGHT[it] - WARM[it]) * share).roundToInt() }
        return argb(rgb[0], rgb[1], rgb[2])
    }
    return hueColour((spot - WHITES_END) / (100f - WHITES_END) * 360f)
}

// A bright, fully coloured hue (0 to 360 degrees) as ARGB, like the bar's paint
fun hueColour(hue: Float): Int {
    val chroma = 0.8f  // for lightness 60% and full saturation
    val side = chroma * (1 - abs((hue / 60f) % 2 - 1))
    val base = 0.2f
    val (red, green, blue) = when {
        hue < 60 -> Triple(chroma, side, 0f)
        hue < 120 -> Triple(side, chroma, 0f)
        hue < 180 -> Triple(0f, chroma, side)
        hue < 240 -> Triple(0f, side, chroma)
        hue < 300 -> Triple(side, 0f, chroma)
        else -> Triple(chroma, 0f, side)
    }
    return argb(((red + base) * 255).roundToInt(), ((green + base) * 255).roundToInt(), ((blue + base) * 255).roundToInt())
}

// An opaque colour from its red, green and blue (0 to 255)
fun argb(red: Int, green: Int, blue: Int): Int {
    return (0xFF shl 24) or (red.coerceIn(0, 255) shl 16) or (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)
}

// The colour at a spot on the bar in words, like "Warm white" or "Purple"
fun colourName(position: Int): String {
    val spot = position.coerceIn(0, 100)

    // Whites, then the hue names around the wheel
    if (spot <= WHITES_END / 2) {
        return "Warm white"
    } else if (spot <= WHITES_END) {
        return "Daylight"
    }
    return HUE_NAMES[((spot - WHITES_END) / (100f - WHITES_END) * 12).roundToInt()]
}

// The white's colour temperature at a spot in the whites (2700 K to 6500 K, to the nearest 100), 0 in the hues
fun kelvinAt(position: Int): Int {
    // Only the whites have a temperature
    if (position > WHITES_END) {
        return 0
    }
    val kelvin = WARM_KELVIN + (DAYLIGHT_KELVIN - WARM_KELVIN) * position.coerceAtLeast(0) / WHITES_END.toFloat()
    return (kelvin / 100).roundToInt() * 100
}

// Where a light's colour sits on the bar: white by its temperature, a colour ("#rrggbb") by its hue
fun positionOf(hex: String, kelvin: Int): Int {
    // White light sits among the whites
    if (kelvin > 0) {
        val share = (kelvin - WARM_KELVIN) / (DAYLIGHT_KELVIN - WARM_KELVIN).toFloat()
        return (share.coerceIn(0f, 1f) * WHITES_END).roundToInt()
    }
    val value = hex.removePrefix("#").toIntOrNull(16) ?: return 0
    val red = (value shr 16 and 0xFF) / 255f
    val green = (value shr 8 and 0xFF) / 255f
    val blue = (value and 0xFF) / 255f
    val high = maxOf(red, green, blue)
    val low = minOf(red, green, blue)

    // A colour with almost no hue is a white
    if (high - low < 0.15f) {
        return WHITES_END / 2
    }
    val hue = when (high) {
        red -> 60 * (((green - blue) / (high - low)) % 6)
        green -> 60 * ((blue - red) / (high - low) + 2)
        else -> 60 * ((red - green) / (high - low) + 4)
    }.let { if (it < 0) it + 360 else it }
    return (WHITES_END + hue / 360f * (100 - WHITES_END)).roundToInt().coerceIn(WHITES_END + 1, 100)
}

// The colour as "#rrggbb", for Nestor
fun hexOf(colour: Int): String {
    return "#%06x".format(colour and 0xFFFFFF)
}

// One group of lights as the widget shows it: Nestor's name for it ("living room"), whether any light is on, the
// brightness (1 to 100), where its colour sits on the bar, the mood playing (blank for none) and whether any of its
// lights answered
data class LightGroup(val key: String, val on: Boolean, val level: Int, val position: Int, val mood: String = "",
    val answered: Boolean = true)

// A saved mood: its name and whether it asks for colours each time
data class LightMood(val name: String, val asksColours: Boolean)

// A group's name for people: "living room" becomes "Living room", no group becomes "Lights"
fun groupLabel(key: String): String {
    return key.ifBlank { "lights" }.replaceFirstChar { it.uppercase() }
}

// The groups in Nestor's lights_status answer, in the order their lights come: each is on when any light is, and
// takes its brightness, colour and mood from its first light that's on
fun lightGroups(statusJson: String): List<LightGroup> {
    val lights = runCatching { MAPPER.readTree(statusJson).path("lights") }.getOrNull() ?: return emptyList()
    val byGroup = linkedMapOf<String, MutableList<com.fasterxml.jackson.databind.JsonNode>>()

    // Gather the lights by group
    for (light in lights) {
        byGroup.getOrPut(light.path("group").asText("")) { mutableListOf() }.add(light)
    }
    return byGroup.map { (key, members) ->
        val lit = members.firstOrNull { it.path("on").asBoolean(false) }
        val answered = members.any { it.path("answered").asBoolean(true) }
        val mood = members.map { it.path("mood").asText("") }.firstOrNull { it.isNotBlank() }.orEmpty()

        // A lit group shows its first lit light; a dark one keeps a middle brightness and warm white
        if (lit == null) {
            LightGroup(key, false, 50, WHITES_END / 2, mood, answered)
        } else {
            LightGroup(key, true, lit.path("brightness").asInt(50).coerceIn(1, 100),
                positionOf(lit.path("color").asText(""), lit.path("white_kelvin").asInt(0)), mood, answered)
        }
    }
}

// The saved moods in Nestor's list_moods answer
fun lightMoods(listJson: String): List<LightMood> {
    val moods = runCatching { MAPPER.readTree(listJson) }.getOrNull() ?: return emptyList()
    return moods.map { LightMood(it.path("name").asText(""), it.path("colors").asText("") == "asked each time") }
        .filter { it.name.isNotBlank() }
}

// What a group's second line says: "Orange · 70%", the mood playing, or "Off"
fun groupStatus(group: LightGroup): String {
    // Off, a mood, or a colour
    if (!group.on) {
        return "Off"
    }
    return "${group.mood.ifBlank { colourName(group.position) }} · ${group.level}%"
}

// Nestor's set_lights input: which lights, on or off or keep, a colour or a white, and a brightness (0 keeps it)
fun setLightsInput(lights: String, power: String, colour: String = "", kelvin: Int = 0,
    brightness: Int = 0): Map<String, Any> {
    return mapOf("lights" to lights, "power" to power, "color" to colour, "white_kelvin" to kelvin,
        "brightness" to brightness)
}

// set_lights for a spot on the colour bar: a white by its temperature, or the colour itself
fun colourInput(lights: String, position: Int): Map<String, Any> {
    val kelvin = kelvinAt(position)
    return setLightsInput(lights, "on", if (kelvin > 0) "" else hexOf(colourAt(position)), kelvin)
}

// use_mood for a saved mood; one that asks for colours gets the group's colour now
fun moodInput(mood: LightMood, lights: String, position: Int): Map<String, Any> {
    val colours = if (mood.asksColours) listOf(hexOf(colourAt(position))) else emptyList()
    return mapOf("name" to mood.name, "lights" to lights, "colors" to colours)
}
