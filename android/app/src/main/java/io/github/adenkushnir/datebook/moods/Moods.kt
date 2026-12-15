// The lights' saved moods as Datebook keeps them: reading Nestor's answers (saved moods, what's playing), the moods
// ticked for the Lights widget in tick order, which lights the Moods list sends to, and the pings
// Nestor sends when the moods or the lights change at home
package io.github.adenkushnir.datebook.moods
import android.content.Context
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.github.adenkushnir.datebook.widgets.ALL_LIGHTS
import io.github.adenkushnir.datebook.widgets.refreshLightsWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
const val MOODS_CHANGED = "moods"  // what a ping says changed: the saved moods,
const val LIGHTS_CHANGED = "lights"  // or what the lights show
const val WIDGET_MOODS = 2  // the Lights widget shows the first two ticked moods
val EFFECTS = listOf("steady", "breathe", "drift", "flicker", "lightning", "party")  // Nestor's effects
val SPEEDS = listOf("slow", "medium", "fast")
private const val WIDGET_SETTLE_MILLIS = 1_500L  // a run of pings redraws the widget once
private val JSON = jacksonObjectMapper()
// Nestor's colour names and what they look like
val NAMED_COLOURS = mapOf("red" to 0xFF0000, "orange" to 0xFF6E00, "amber" to 0xFF9600, "gold" to 0xFFBE28,
    "yellow" to 0xFFE100, "lime" to 0x96FF00, "green" to 0x00DC3C, "teal" to 0x00B4A0, "aqua" to 0x0EA0D2,
    "cyan" to 0x00DCFF, "blue" to 0x003CFF, "indigo" to 0x4B00FF, "purple" to 0x8C28FF, "violet" to 0xAA5AFF,
    "pink" to 0xFF46AA, "magenta" to 0xFF00C8, "white" to 0xFFFFFF, "warm white" to 0xFFA657,
    "cool white" to 0xDCEBFF)

// A saved mood: its name, colours ("#rrggbb" or names), effect, speed, brightness, whether it asks for colours each
// time, when it was saved ("2026-12-14T15:20:00") and its wall animation as JSON ("" for none)
data class SavedMood(val name: String, val colours: List<String>, val effect: String = "steady",
    val speed: String = "medium", val brightness: Int = 70, val asksColours: Boolean = false, val saved: String = "",
    val animation: String = "")

// A mood playing at home: the mood and the groups showing it ("wall", "living room")
data class PlayingMood(val mood: SavedMood, val groups: List<String>)

// A mood from Nestor's JSON (a saved one from list_moods, or one playing from lights_status)
fun moodOf(node: JsonNode): SavedMood {
    val colours = node.path("saved_colors").takeIf { it.isArray } ?: node.path("colors")
    val animation = node.path("animation")
    return SavedMood(node.path("name").asText(""), colours.filter { it.isTextual }.map { it.asText() },
        node.path("effect").asText("steady"), node.path("speed").asText("medium"),
        node.path("brightness").asInt(70).coerceIn(1, 100),
        node.path("asks_for_colors").asBoolean(node.path("colors").asText("") == "asked each time"),
        node.path("saved").asText(""), if (animation.isObject) JSON.writeValueAsString(animation) else "")
}

// The saved moods in Nestor's list_moods answer, oldest first
fun savedMoods(listJson: String): List<SavedMood> {
    val list = runCatching { JSON.readTree(listJson) }.getOrNull() ?: return emptyList()
    return list.map { moodOf(it) }.filter { it.name.isNotBlank() }
}

// The moods playing in Nestor's lights_status answer
fun playingMoods(statusJson: String): List<PlayingMood> {
    val moods = runCatching { JSON.readTree(statusJson).path("moods") }.getOrNull() ?: return emptyList()
    return moods.map { entry -> PlayingMood(moodOf(entry.path("mood")), entry.path("groups").map { it.asText() }) }
        .filter { it.mood.name.isNotBlank() }
}

// The mood playing on the lights a target names (a group, or every light), or null
fun playingOn(playing: List<PlayingMood>, target: String): PlayingMood? {
    return if (target == ALL_LIGHTS) playing.firstOrNull() else playing.firstOrNull { target in it.groups }
}

// A colour as Nestor writes it ("#ff7a2e" or a name like "amber") as 0xRRGGBB; unknown ones are a soft white
fun colourValue(text: String): Int {
    val clean = text.trim().lowercase()
    return NAMED_COLOURS[clean] ?: clean.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16) ?: 0xDCE6F0
}

// What Nestor's preview_mood and save tools take for a mood on some lights
fun previewInput(mood: SavedMood, lights: String): Map<String, Any> {
    return mapOf("lights" to lights, "name" to mood.name.ifBlank { "New mood" }, "colors" to mood.colours,
        "effect" to mood.effect, "speed" to mood.speed, "brightness" to mood.brightness,
        "animation" to mood.animation)
}

// The moods for the Lights widget: the ticked ones in tick order (only those still saved), or the first saved ones
// when none are ticked
fun widgetMoods(saved: List<String>, ticked: List<String>): List<String> {
    val picked = ticked.filter { it in saved }
    return picked.ifEmpty { saved }.take(WIDGET_MOODS)
}

// The Moods list's own memory: ticked moods in order, where moods go, and the moods as last seen (for away from home)
class MoodPicks(context: Context) {
    private val prefs = context.getSharedPreferences("datebook-moods", Context.MODE_PRIVATE)

    // The ticked moods, in the order they were ticked
    fun ticked(): List<String> {
        return runCatching { JSON.readValue<List<String>>(prefs.getString("ticked", "[]").orEmpty()) }
            .getOrDefault(emptyList())
    }

    // Tick a mood (it goes last) or untick it
    fun setTicked(name: String, on: Boolean) {
        val now = ticked().filter { it != name } + if (on) listOf(name) else emptyList()
        prefs.edit().putString("ticked", JSON.writeValueAsString(now)).apply()
    }

    // A mood took a new name: its tick follows it, in its place
    fun renamed(old: String, new: String) {
        val ticks = ticked().map { if (it == old) new else it }
        prefs.edit().putString("ticked", JSON.writeValueAsString(ticks)).apply()
    }

    // Which lights moods go to: a group ("wall"), or every light; blank before one is picked
    fun target(): String {
        return prefs.getString("target", "").orEmpty()
    }

    // Send moods to these lights from now on
    fun setTarget(target: String) {
        prefs.edit().putString("target", target).apply()
    }

    // list_moods's answer as last seen ("" before Nestor first answered)
    fun lastMoods(): String {
        return prefs.getString("moods", "").orEmpty()
    }

    // Remember list_moods's answer
    fun setLastMoods(json: String) {
        prefs.edit().putString("moods", json).apply()
    }
}

// Nestor's pings that the moods or the lights changed at home: the Moods list listens, and the Lights widget redraws
// (once for a run of pings)
object MoodEvents {
    private val flow = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val changes: SharedFlow<String> = flow
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var widget: Job? = null

    // Nestor said the moods ("moods") or the lights ("lights") changed
    fun changed(context: Context, kind: String) {
        flow.tryEmit(kind)
        val appContext = context.applicationContext

        // Wait for the run of changes to settle, then redraw the widget once
        synchronized(this) {
            widget?.cancel()
            widget = scope.launch {
                delay(WIDGET_SETTLE_MILLIS)
                runCatching { refreshLightsWidget(appContext) }
            }
        }
    }
}
