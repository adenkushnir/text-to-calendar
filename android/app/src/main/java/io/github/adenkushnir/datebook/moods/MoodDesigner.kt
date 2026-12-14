// The mood designer: one screen to make or change a mood, live on the real lights as you change it. The preview sits
// on top with the lights switch; under it Controls (name, colours, effect, speed, brightness and the wall
// animation's pattern tiles) or Chat (Nestor asks tap-to-pick questions, then shows looks). Save keeps it; Back
// without saving puts the lights back as they were.
package io.github.adenkushnir.datebook.moods
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.github.adenkushnir.datebook.DatebookCard
import io.github.adenkushnir.datebook.Muted
import io.github.adenkushnir.datebook.SectionLabel
import io.github.adenkushnir.datebook.TopBar
import io.github.adenkushnir.datebook.nestor.NestorLink
import io.github.adenkushnir.datebook.ui.DatebookIcons
import io.github.adenkushnir.datebook.ui.GelButton
import io.github.adenkushnir.datebook.ui.GlassButton
import io.github.adenkushnir.datebook.ui.GlassField
import io.github.adenkushnir.datebook.ui.Segment
import io.github.adenkushnir.datebook.ui.SegmentedBar
import io.github.adenkushnir.datebook.ui.theme.AeroBlueLight
import io.github.adenkushnir.datebook.widgets.ALL_LIGHTS
import io.github.adenkushnir.datebook.widgets.LightsStore
import io.github.adenkushnir.datebook.widgets.setLightsInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
const val VIEW_CONTROLS = "controls"
const val VIEW_CHAT = "chat"
const val MAX_COLOURS = 4
private const val LIVE_MILLIS = 400L  // changes settle this long before the lights are sent them
private val ME_SHAPE = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
private val ME_GEL = Brush.verticalGradient(listOf(Color(0xFF52C0F6), Color(0xFF178DE0)))
private val TILE_SHAPE = RoundedCornerShape(12.dp)
private val JSON = jacksonObjectMapper()
private val NEW_MOOD = SavedMood("", listOf("#ffa657", "#7a1e5a"), "drift", "slow", 60)

// One line of the mood chat: yours, or Nestor's with its tap-to-pick choices
class ChatLine(val mine: Boolean, val text: String, val choices: List<String> = emptyList())

// The lights as they were when the designer opened, to put back if it closes without saving: the moods playing, and
// each group's set_lights input for how it looked
class LightsBefore(val playing: List<PlayingMood>, val groups: Map<String, Map<String, Any>>)

// Read how every group looks now from Nestor's lights_status answer
fun lightsBefore(statusJson: String): LightsBefore {
    val lights = runCatching { JSON.readTree(statusJson).path("lights") }.getOrNull()
    val groups = linkedMapOf<String, Map<String, Any>>()

    // The first light of each group stands for it
    for (light in lights ?: emptyList()) {
        val group = light.path("group").asText("")

        // A group's first light that answered
        if (group !in groups && light.path("answered").asBoolean(true)) {
            val on = light.path("on").asBoolean(false)
            groups[group] = setLightsInput(group, if (on) "on" else "off", light.path("color").asText(""),
                light.path("white_kelvin").asInt(0), if (on) light.path("brightness").asInt(0) else 0)
        }
    }
    return LightsBefore(playingMoods(statusJson), groups)
}

// Put back the groups the designer used (touched holds the targets it sent to): a mood that was playing there plays
// again, else each group gets its colour, brightness and power back
suspend fun putBack(context: Context, before: LightsBefore, touched: Set<String>) {
    val groups = if (ALL_LIGHTS in touched) before.groups.keys else touched.filter { it in before.groups.keys }

    // Each group the designer changed
    for (group in groups) {
        val playing = before.playing.firstOrNull { group in it.groups }

        // Its mood again, or how it looked
        if (playing != null) {
            NestorLink.tool(context, "preview_mood", previewInput(playing.mood, group))
        } else {
            before.groups[group]?.let { NestorLink.tool(context, "set_lights", it) }
        }
    }
}

// The designer for a saved mood by name ("" for a new one); onDone leaves it
@Composable
fun MoodDesigner(name: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picks = remember { MoodPicks(context) }
    val groups = remember { LightsStore(context).groups().map { it.key }.filter { it.isNotBlank() } }
    var target by remember { mutableStateOf(moodTarget(context, groups)) }
    var mood by remember { mutableStateOf(NEW_MOOD) }
    var original by remember { mutableStateOf<SavedMood?>(null) }
    var view by remember { mutableStateOf(VIEW_CONTROLS) }
    var before by remember { mutableStateOf<LightsBefore?>(null) }
    val touched = remember { mutableSetOf<String>() }
    var changes by remember { mutableIntStateOf(0) }  // hand changes, each sent to the lights once they settle
    var problem by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<ChatLine>() }
    var chatId by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    // Load the mood being changed and how the lights look now
    LaunchedEffect(name) {
        NestorLink.tool(context, "lights_status", emptyMap())?.let { before = lightsBefore(it) }

        // A saved mood starts from its look, shown on the lights at once
        if (name.isNotBlank()) {
            val saved = NestorLink.tool(context, "list_moods", emptyMap())?.let { savedMoods(it) }.orEmpty()
                .firstOrNull { it.name == name }
            original = saved
            saved?.let {
                mood = it
                changes += 1
            }
        }
    }

    // Send each hand change to the lights once it settles (a newer change cancels the wait)
    LaunchedEffect(changes, target) {
        // Nothing to show before the first change
        if (changes == 0) {
            return@LaunchedEffect
        }
        delay(LIVE_MILLIS)
        touched.add(target)
        problem = if (NestorLink.tool(context, "preview_mood", previewInput(mood, target)) == null)
            "Nestor didn't answer, so the lights didn't change. Is the phone on the home Wi-Fi?" else ""
    }
    val change: (SavedMood) -> Unit = { changed ->
        mood = changed
        changes += 1
    }

    // Leave without saving: the lights go back as they were
    val leave: () -> Unit = {
        val was = before
        scope.launch {
            // Only lights the designer changed go back
            if (was != null && touched.isNotEmpty()) {
                putBack(context, was, touched)
            }
        }
        onDone()
    }
    BackHandler(enabled = !saving) { leave() }

    // Save: show the look on the lights, keep it under its name, and drop the old name if it changed
    val save: () -> Unit = {
        saving = true
        scope.launch {
            val oldName = original?.name.orEmpty()
            val newName = mood.name.trim().ifBlank { "New mood" }
            val shown = NestorLink.tool(context, "preview_mood", previewInput(mood.copy(name = newName), target))
            val saved = shown != null && NestorLink.tool(context, "save_mood", mapOf("name" to newName,
                "lights" to target)) != null

            // A renamed mood keeps its tick and loses its old copy
            if (saved && oldName.isNotBlank() && oldName != newName) {
                NestorLink.tool(context, "delete_mood", mapOf("name" to oldName))
                picks.renamed(oldName, newName)
            }
            saving = false

            // Saved: back to the list; otherwise say why
            if (saved) {
                MoodEvents.changed(context, MOODS_CHANGED)
                onDone()
            } else {
                problem = "Nestor didn't save it. Is the phone on the home Wi-Fi?"
            }
        }
    }

    // Send a chat message (typed or a tapped choice), then show Nestor's reply and its look
    val send: (String) -> Unit = { text ->
        lines.add(ChatLine(true, text))
        busy = true
        scope.launch {
            val reply = NestorLink.moodChat(context, chatId, text, target, previewInput(mood, target))
            val json = reply?.let { runCatching { JSON.readTree(it) }.getOrNull() }
            busy = false

            // No answer: say so in the chat
            if (json == null) {
                lines.add(ChatLine(false, "Nestor couldn't answer just now. Is the phone on the home Wi-Fi?"))
                return@launch
            }
            chatId = json.path("chat").asText("")
            touched.add(target)
            val savedAs = json.path("saved").asText("")
            lines.add(ChatLine(false, json.path("reply").asText(""), json.path("choices").map { it.asText() }))
            val look = json.path("look")

            // The chat's look fills in the controls (it's already on the lights); a saved mood keeps its name
            if (look.isObject) {
                val shown = moodOf(look)
                mood = shown.copy(name = savedAs.ifBlank { original?.name ?: shown.name })
            }

            // Saved in the chat: it's now the mood being edited, and leaving keeps the lights as saved
            if (savedAs.isNotBlank()) {
                original = mood.copy(name = savedAs)
                NestorLink.tool(context, "lights_status", emptyMap())?.let { before = lightsBefore(it) }
                MoodEvents.changed(context, MOODS_CHANGED)
            }
        }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (name.isBlank()) "Design a mood" else "Edit ${name}", onBack = leave)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MoodPreview(mood, wallLit = target != "living room", lampsLit = target != "wall")
            TargetSwitch(groups, target) { picked ->
                target = picked
                picks.setTarget(picked)
            }
            SegmentedBar(listOf(Segment(VIEW_CONTROLS, DatebookIcons.Sliders, "Controls"),
                Segment(VIEW_CHAT, DatebookIcons.Sparkle, "Chat")), view, { view = it })

            // Say when the lights didn't take a change
            if (problem.isNotBlank()) {
                Muted(problem)
            }
        }

        // The picked part
        if (view == VIEW_CHAT) {
            MoodChat(lines, busy, Modifier.weight(1f), send)
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Controls(mood, change)
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassButton(onClick = leave, enabled = !saving) {
                Text("Cancel")
            }
            Text("", Modifier.weight(1f))
            GelButton(onClick = save, green = true, enabled = !saving && mood.colours.isNotEmpty()) {
                Text(if (saving) "Saving…" else "Save")
            }
        }
    }
}

// The hand controls: the name, then cards for colours, the effect (with speed and brightness) and the wall animation
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(mood: SavedMood, change: (SavedMood) -> Unit) {
    var picked by remember { mutableIntStateOf(0) }
    val (pattern, motion) = patternOf(mood.animation)
    GlassField(mood.name, { change(mood.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text("Name") },
        singleLine = true)
    SectionLabel("Colours")
    DatebookCard {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            // Each colour; the one being changed has a ring
            mood.colours.forEachIndexed { index, colour ->
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or colourValue(colour)))
                    .border(if (index == picked) 3.dp else 1.dp, Color.White.copy(alpha = if (index == picked) 1f
                        else 0.4f), CircleShape).clickable { picked = index })
            }

            // Another colour, up to four
            if (mood.colours.size < MAX_COLOURS) {
                GlassButton(onClick = {
                    picked = mood.colours.size
                    change(mood.copy(colours = mood.colours + mood.colours.last()))
                }, small = true) {
                    Text("+")
                }
            }

            // Take the ringed colour away, keeping at least one
            if (mood.colours.size > 1) {
                GlassButton(onClick = {
                    change(mood.copy(colours = mood.colours.filterIndexed { index, _ -> index != picked }))
                    picked = 0
                }, small = true) {
                    Text("Remove")
                }
            }
        }
        Muted("Tap a colour, then pick what it becomes:")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Each colour Nestor knows by name
            for ((colourName, value) in NAMED_COLOURS) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or value))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    .semantics { contentDescription = colourName }.clickable {
                        val colours = mood.colours.toMutableList()
                        colours[picked.coerceIn(0, colours.size - 1)] = "#%06x".format(value)
                        change(mood.copy(colours = colours))
                    })
            }
        }
    }
    SectionLabel("Effect")
    DatebookCard {
        Choices(EFFECTS, mood.effect) { change(mood.copy(effect = it)) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Speed", fontSize = 13.sp, modifier = Modifier.width(76.dp))
            Choices(SPEEDS, mood.speed) { change(mood.copy(speed = it)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Brightness", fontSize = 13.sp, modifier = Modifier.width(76.dp))
            Slider(mood.brightness.toFloat(), { change(mood.copy(brightness = it.toInt().coerceIn(1, 100))) },
                valueRange = 1f..100f, modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AeroBlueLight))
            Text("${mood.brightness}%", fontSize = 13.sp, modifier = Modifier.width(40.dp))
        }
    }
    SectionLabel("Wall animation")
    DatebookCard {
        Muted("The wall strip can move on its own; the lamps keep the effect.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Each pattern tile, the picked one glowing
            for (tile in PATTERN_TILES) {
                PatternTileView(tile, mood, tile.id == pattern) {
                    change(mood.copy(animation = animationOf(tile.id, "")))
                }
            }

            // An animation made by chat or John that the tiles can't show stays as it is
            if (pattern == CUSTOM_PATTERN) {
                PatternTileView(PatternTile(CUSTOM_PATTERN, "Custom", emptyList()), mood, true) {}
            }
        }
        val tile = PATTERN_TILES.firstOrNull { it.id == pattern && pattern.isNotBlank() }

        // The picked pattern's motions
        if (tile != null && tile.motions.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Motion", fontSize = 13.sp, modifier = Modifier.width(76.dp))
                Choices(tile.motions, motion.ifBlank { tile.motions.first() }) {
                    change(mood.copy(animation = animationOf(tile.id, it)))
                }
            }
        }
    }
}

// A row of choices, the picked one in gel
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(choices: List<String>, picked: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // One button per choice
        for (choice in choices) {
            val label = choice.replace("-", " then ").replaceFirstChar { it.uppercase() }

            // The picked one glows
            if (choice == picked) {
                GelButton(onClick = {}, small = true) {
                    Text(label)
                }
            } else {
                GlassButton(onClick = { onPick(choice) }, small = true) {
                    Text(label)
                }
            }
        }
    }
}

// One pattern tile: a little strip drawn in the mood's colours with that pattern, and its name
@Composable
private fun PatternTileView(tile: PatternTile, mood: SavedMood, picked: Boolean, onPick: () -> Unit) {
    val sample = stripFrame(mood.copy(animation = if (tile.id == CUSTOM_PATTERN) mood.animation
        else animationOf(tile.id, ""), effect = "steady"), 0.9f)
    val edge = if (picked) Color.White else Color.White.copy(alpha = 0.3f)
    Column(Modifier.width(86.dp).clip(TILE_SHAPE).background(if (picked) Color(0x5552C0F6) else Color(0x22FFFFFF))
        .border(if (picked) 2.dp else 1.dp, edge, TILE_SHAPE).clickable(onClick = onPick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val width = size.width / sample.size

            // Each segment of the little strip
            sample.forEachIndexed { index, colour ->
                drawRoundRect(Color(0xFF000000.toInt() or colour), Offset(index * width, 0f),
                    Size(width - 1.5f, size.height), CornerRadius(2f))
            }
        }
        Text(tile.label, fontSize = 12.sp, fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal)
    }
}

// The chat: your messages in blue gel on the right, Nestor's on glass with its choices, then a field and Send
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodChat(lines: List<ChatLine>, busy: Boolean, modifier: Modifier, send: (String) -> Unit) {
    var typed by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(lines.size, busy) {
        // Keep the newest line in view
        if (lines.isNotEmpty()) {
            list.animateScrollToItem(lines.size)
        }
    }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(16.dp)) {
            // How it works, in an empty chat
            if (lines.isEmpty()) {
                item {
                    DatebookCard {
                        Text("Design it by chatting", fontWeight = FontWeight.SemiBold)
                        Muted("Say what it's for, like \"a cozy rainy evening\". Nestor asks a few quick questions, " +
                            "then shows looks on your lights. Tap Save when you like one. It can do anything else " +
                            "with the lights too: \"living room off\", \"play Movie Time\", \"rename that one\".")
                    }
                }
            }
            items(lines) { line ->
                ChatLineView(line, lines.lastOrNull() == line && !busy, send)
            }
            item {
                // Say Nestor is working
                if (busy) {
                    Muted("Thinking…")
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassField(typed, { typed = it }, Modifier.weight(1f), label = { Text("Describe a mood…") })
            GelButton(enabled = typed.isNotBlank() && !busy, onClick = {
                val text = typed.trim()
                typed = ""
                send(text)
            }) {
                Text("Send")
            }
        }
    }
}

// One chat line: yours as a gel bubble, Nestor's as a card with its choices (only the newest can be tapped)
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatLineView(line: ChatLine, latest: Boolean, send: (String) -> Unit) {
    // Yours on the right, Nestor's on glass
    if (line.mine) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(line.text, color = Color.White, modifier = Modifier.widthIn(max = 300.dp).clip(ME_SHAPE)
                .background(ME_GEL).padding(horizontal = 12.dp, vertical = 9.dp))
        }
    } else {
        DatebookCard {
            Text(line.text)

            // Its tap-to-pick choices
            if (line.choices.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // One button per choice
                    for (choice in line.choices) {
                        GlassButton(onClick = { send(choice) }, small = true, enabled = latest) {
                            Text(choice)
                        }
                    }
                }
            }
        }
    }
}
