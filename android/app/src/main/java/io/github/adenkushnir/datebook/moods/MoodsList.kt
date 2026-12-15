// The Moods list on the Lists tab: which lights moods go to (Wall, Living room or Both), the mood playing there with
// Stop, brightness and speed, then every saved mood (tap to play, tick the ones the Lights widget shows, a ⋯ menu to
// edit, rename, ask for colours or delete) and a last row to design a new one
package io.github.adenkushnir.datebook.moods
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.adenkushnir.datebook.DatebookCard
import io.github.adenkushnir.datebook.Muted
import io.github.adenkushnir.datebook.SectionLabel
import io.github.adenkushnir.datebook.nestor.NestorLink
import io.github.adenkushnir.datebook.ui.DatebookIcons
import io.github.adenkushnir.datebook.ui.GelButton
import io.github.adenkushnir.datebook.ui.GlassButton
import io.github.adenkushnir.datebook.ui.GlassField
import io.github.adenkushnir.datebook.ui.PlainButton
import io.github.adenkushnir.datebook.ui.theme.AeroBlueLight
import io.github.adenkushnir.datebook.widgets.ALL_LIGHTS
import io.github.adenkushnir.datebook.widgets.LightsStore
import io.github.adenkushnir.datebook.widgets.groupLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
private const val SETTLE_MILLIS = 700L  // the lights take a moment to show a change before they're read again

// What the Moods list shows: the saved moods, what's playing, the light groups, and whether Nestor answered
class MoodsState(val moods: List<SavedMood> = emptyList(), val playing: List<PlayingMood> = emptyList(),
    val groups: List<String> = emptyList(), val home: Boolean = true, val loaded: Boolean = false)

// Load the moods and what's playing from Nestor (the moods as last seen when it can't be reached)
suspend fun loadMoods(context: android.content.Context): MoodsState {
    val picks = MoodPicks(context)
    val listed = NestorLink.tool(context, "list_moods", emptyMap())
    val status = NestorLink.tool(context, "lights_status", emptyMap())
    val groups = LightsStore(context).groups().map { it.key }.filter { it.isNotBlank() }

    // Away from home (or Nestor stopped): the moods as last seen
    if (listed == null) {
        return MoodsState(savedMoods(picks.lastMoods()), emptyList(), groups, home = false, loaded = true)
    }
    picks.setLastMoods(listed)
    return MoodsState(savedMoods(listed), status?.let { playingMoods(it) }.orEmpty(), groups, loaded = true)
}

// Where moods go when nothing is picked yet: the widget's picked group, else every light
fun moodTarget(context: android.content.Context, groups: List<String>): String {
    val saved = MoodPicks(context).target()
    return when {
        saved == ALL_LIGHTS || saved in groups -> saved
        groups.isEmpty() -> ALL_LIGHTS
        else -> LightsStore(context).picked(LightsStore(context).groups()).ifBlank { groups.first() }
    }
}

// The Moods list; onDesign opens the designer for a saved mood by name ("" for a new one)
@Composable
fun MoodsList(onDesign: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picks = remember { MoodPicks(context) }
    var state by remember { mutableStateOf(MoodsState()) }
    var loads by remember { mutableIntStateOf(0) }
    var ticked by remember { mutableStateOf(picks.ticked()) }
    var renaming by remember { mutableStateOf<SavedMood?>(null) }
    var deleting by remember { mutableStateOf<SavedMood?>(null) }
    var problem by remember { mutableStateOf("") }
    val target = moodTarget(context, state.groups)

    // Load now, again after each of our changes, and whenever Nestor says the moods or lights changed
    LaunchedEffect(loads) {
        state = loadMoods(context)
    }
    LaunchedEffect(Unit) {
        MoodEvents.changes.collect { loads += 1 }
    }

    // Run a tool, then load again once the lights have settled; says so when Nestor didn't take it
    val run: (String, Map<String, Any>) -> Unit = { tool, input ->
        scope.launch {
            problem = if (NestorLink.tool(context, tool, input) == null) "Nestor didn't answer. Is the phone on the " +
                "home Wi-Fi?" else ""
            delay(SETTLE_MILLIS)
            loads += 1
        }
    }
    TargetSwitch(state.groups, target) { picked ->
        picks.setTarget(picked)
        loads += 1
    }

    // Away from home the list can't play anything
    if (state.loaded && !state.home) {
        DatebookCard {
            Muted("Away from home: these are your moods as last seen. Playing and changing them works on the home " +
                "Wi-Fi.")
        }
    } else if (problem.isNotBlank()) {
        DatebookCard {
            Muted(problem)
        }
    }
    playingOn(state.playing, target)?.let { playing ->
        NowPlaying(playing, target, run)
    }
    SectionLabel("Saved moods")
    DatebookCard {
        // Say how ticking works, or that there are none yet
        if (state.moods.isEmpty()) {
            Muted(if (state.loaded) "No saved moods yet. Design one below, or ask John for a mood and say \"save it\"."
                else "Loading your moods…")
        } else {
            Muted("Tap a mood to play it. The first $WIDGET_MOODS you tick show on the Lights widget.")
        }

        // One row per saved mood, a line between them
        state.moods.forEachIndexed { index, mood ->
            // A line above every mood but the first
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
            val order = ticked.filter { name -> state.moods.any { it.name == name } }.indexOf(mood.name)
            MoodRow(mood, order, state.home,
                onPlay = {
                    run("use_mood", mapOf("name" to mood.name, "lights" to target,
                        "colors" to if (mood.asksColours) mood.colours else emptyList<String>()))
                },
                onTick = { on ->
                    picks.setTicked(mood.name, on)
                    ticked = picks.ticked()
                    MoodEvents.changed(context, MOODS_CHANGED)  // the widget shows the new ticks
                },
                onEdit = { onDesign(mood.name) },
                onRename = { renaming = mood },
                onAskColours = { run("mood_asks_colors", mapOf("name" to mood.name, "ask" to !mood.asksColours)) },
                onDelete = { deleting = mood })
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(Modifier.fillMaxWidth().clickable(enabled = state.home) { onDesign("") }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(DatebookIcons.Plus, contentDescription = null, tint = AeroBlueLight, modifier = Modifier.size(22.dp))
            Text("Design a new mood", color = AeroBlueLight, fontWeight = FontWeight.SemiBold)
        }
    }

    // Give a mood a new name
    renaming?.let { mood ->
        RenameDialog(mood, onDismiss = { renaming = null }) { name ->
            renaming = null
            picks.renamed(mood.name, name)
            ticked = picks.ticked()
            run("rename_mood", mapOf("name" to mood.name, "new_name" to name))
        }
    }

    // Delete a mood once you're sure
    deleting?.let { mood ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text("Delete ${mood.name}?") },
            text = { Text("It's gone from Nestor too, and can't be brought back.") },
            confirmButton = {
                PlainButton(onClick = {
                    deleting = null
                    picks.setTicked(mood.name, false)
                    ticked = picks.ticked()
                    run("delete_mood", mapOf("name" to mood.name))
                }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                PlainButton(onClick = { deleting = null }) {
                    Text("Cancel")
                }
            })
    }
}

// The switch for where moods go: each group and Both, the picked one in gel
@Composable
fun TargetSwitch(groups: List<String>, target: String, onPick: (String) -> Unit) {
    val choices = groups + if (groups.size > 1 || groups.isEmpty()) listOf(ALL_LIGHTS) else emptyList()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // One button per choice
        for (choice in choices) {
            val label = if (choice == ALL_LIGHTS) "Both" else groupLabel(choice)

            // The picked one glows
            if (choice == target) {
                GelButton(onClick = {}, small = true, modifier = Modifier.weight(1f)) {
                    Text(label, maxLines = 1)
                }
            } else {
                GlassButton(onClick = { onPick(choice) }, small = true, modifier = Modifier.weight(1f)) {
                    Text(label, maxLines = 1)
                }
            }
        }
    }
}

// The mood playing on the picked lights: its name and colours, Stop, its brightness and its speed
@Composable
private fun NowPlaying(playing: PlayingMood, target: String, run: (String, Map<String, Any>) -> Unit) {
    var level by remember(playing.mood) { mutableFloatStateOf(playing.mood.brightness.toFloat()) }
    DatebookCard(accent = true) {
        SectionLabel("Now playing")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ColourDots(playing.mood.colours, 22)
            Column(Modifier.weight(1f)) {
                Text(playing.mood.name, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Muted("On ${playing.groups.joinToString(" and ") { groupLabel(it).lowercase() }}")
            }
            GlassButton(onClick = { run("set_lights", mapOf("lights" to target, "power" to "keep", "color" to "",
                "white_kelvin" to 0, "brightness" to 0)) }, small = true) {
                Text("Stop")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Brightness", fontSize = 13.sp, modifier = Modifier.width(76.dp))
            Slider(level, { level = it }, valueRange = 1f..100f, modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AeroBlueLight),
                onValueChangeFinished = { run("adjust_mood", mapOf("lights" to target, "brightness" to level.toInt())) })
            Text("${level.toInt()}%", fontSize = 13.sp, modifier = Modifier.width(40.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Speed", fontSize = 13.sp, modifier = Modifier.width(76.dp))

            // One button per speed, the playing one in gel
            for (speed in SPEEDS) {
                val label = speed.replaceFirstChar { it.uppercase() }

                // The mood's speed glows
                if (speed == playing.mood.speed) {
                    GelButton(onClick = {}, small = true) {
                        Text(label)
                    }
                } else {
                    GlassButton(onClick = { run("adjust_mood", mapOf("lights" to target, "speed" to speed)) },
                        small = true) {
                        Text(label)
                    }
                }
            }
        }
    }
}

// One saved mood: its tick box (with its place among the ticked ones), colours, name, effect and speed, and its ⋯
// menu; tapping the row plays it
@Composable
private fun MoodRow(mood: SavedMood, order: Int, home: Boolean, onPlay: () -> Unit,
    onTick: (Boolean) -> Unit, onEdit: () -> Unit, onRename: () -> Unit, onAskColours: () -> Unit,
    onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(enabled = home, onClick = onPlay).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(contentAlignment = Alignment.TopEnd) {
            Checkbox(checked = order >= 0, onCheckedChange = onTick)

            // Its place among the ticked moods (the widget shows the first two)
            if (order >= 0) {
                Text("${order + 1}", fontSize = 10.sp, color = AeroBlueLight, modifier = Modifier.offset(x = (-2).dp))
            }
        }
        ColourDots(mood.colours, 18)
        Column(Modifier.weight(1f)) {
            Text(mood.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted(moodLine(mood))
        }
        Box {
            IconButton(onClick = { menu = true }, enabled = home) {
                Icon(DatebookIcons.More, contentDescription = "${mood.name} menu", tint = AeroBlueLight)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Edit look") }, onClick = { menu = false; onEdit() })
                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(if (mood.asksColours) "Keep its colours" else "Ask for colours") },
                    onClick = { menu = false; onAskColours() })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

// A mood's second line: "Drift · slow · wall animation", or that it asks for colours
fun moodLine(mood: SavedMood): String {
    val parts = mutableListOf(mood.effect.replaceFirstChar { it.uppercase() }, mood.speed)

    // Say what's special about it
    if (mood.animation.isNotBlank()) {
        parts.add("wall animation")
    }
    if (mood.asksColours) {
        parts.add("asks for colours")
    }
    return parts.joinToString(" · ")
}

// A mood's colours as overlapping round dots
@Composable
fun ColourDots(colours: List<String>, sizeDp: Int) {
    Row {
        // Each colour, a little over the one before
        colours.take(4).forEachIndexed { index, colour ->
            Box(Modifier.offset(x = (-(sizeDp / 3) * index).dp).size(sizeDp.dp).clip(CircleShape)
                .background(Color(0xFF000000.toInt() or colourValue(colour)))
                .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape))
        }
    }
}

// The dialog to give a mood a new name
@Composable
private fun RenameDialog(mood: SavedMood, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(mood.name) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Rename ${mood.name}") },
        text = {
            GlassField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("New name") }, singleLine = true)
        },
        confirmButton = {
            PlainButton(enabled = name.isNotBlank() && name.trim() != mood.name, onClick = { onSave(name.trim()) }) {
                Text("Save")
            }
        },
        dismissButton = {
            PlainButton(onClick = onDismiss) {
                Text("Cancel")
            }
        })
}
