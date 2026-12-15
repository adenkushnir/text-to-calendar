// Datebook's Lights widget: the Govee lights through Nestor, one card per group (power, and a brightness bar you tap
// to set) with All on or off, the colour bar and the saved moods for the picked group, all on dim light ribbons
// tinted the colour the lights are showing. Away from home it keeps the lights as last seen, dimmed; before pairing
// it says how to pair. Smaller sizes drop the colour bar and moods, then the bars.
package io.github.adenkushnir.datebook.widgets
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.github.adenkushnir.datebook.R
import io.github.adenkushnir.datebook.moods.MoodPicks
import io.github.adenkushnir.datebook.moods.widgetMoods
import io.github.adenkushnir.datebook.ROUTE_SETTINGS_NESTOR
import io.github.adenkushnir.datebook.nestor.NestorLink
import io.github.adenkushnir.datebook.nestor.NestorSettings
import io.github.adenkushnir.datebook.scenery.Scene
import io.github.adenkushnir.datebook.scenery.SceneLight
import kotlinx.coroutines.delay
private val ACTION = ActionParameters.Key<String>("lights-action")
private val GROUP = ActionParameters.Key<String>("lights-group")
private val VALUE = ActionParameters.Key<Int>("lights-value")
private val MOOD = ActionParameters.Key<String>("lights-mood")
private val INK = Color(0xFFEEF5FF)
private val MUTED = Color(0xFFB4C6E0)
private val FADED = Color(0x99B4C6E0)
private const val SETTLE_MILLIS = 600L  // the lights take a moment to show a change before they're read again
private val JSON = jacksonObjectMapper()

// What the widget can show: the lights, the lights as last seen while away from home, or how to pair
enum class LightsView { NORMAL, AWAY, UNPAIRED }

// Everything the widget draws: what it shows, the groups, the saved moods, the group colours and moods go to, and
// the light outside
data class LightsFace(val view: LightsView, val groups: List<LightGroup>, val moods: List<LightMood>,
    val picked: String, val light: SceneLight)

// Remembers the lights as last seen, the saved moods and the group colours go to
class LightsStore(context: Context) {
    private val prefs = context.getSharedPreferences("datebook-lights-widget", Context.MODE_PRIVATE)

    // The groups as last seen (empty before Nestor first answers)
    fun groups(): List<LightGroup> {
        return runCatching { JSON.readValue<List<LightGroup>>(prefs.getString("groups", "[]").orEmpty()) }
            .getOrDefault(emptyList())
    }

    // Remember the groups
    fun setGroups(groups: List<LightGroup>) {
        prefs.edit().putString("groups", JSON.writeValueAsString(groups)).apply()
    }

    // The saved moods as last seen
    fun moods(): List<LightMood> {
        return runCatching { JSON.readValue<List<LightMood>>(prefs.getString("moods", "[]").orEmpty()) }
            .getOrDefault(emptyList())
    }

    // Remember the saved moods
    fun setMoods(moods: List<LightMood>) {
        prefs.edit().putString("moods", JSON.writeValueAsString(moods)).apply()
    }

    // The group colours and moods go to: the one picked if it's still there, else the first
    fun picked(groups: List<LightGroup>): String {
        val saved = prefs.getString("picked", null)
        return if (groups.any { it.key == saved }) saved.orEmpty() else groups.firstOrNull()?.key.orEmpty()
    }

    // Send colours and moods to a group from now on
    fun setPicked(key: String) {
        prefs.edit().putString("picked", key).apply()
    }
}

// What the widget shows now: how to pair, the lights as last seen when Nestor can't be reached, or the lights as
// Nestor reads them (remembered for next time)
suspend fun loadLights(context: Context): LightsFace {
    val store = LightsStore(context)
    val light = lightNow(context)

    val ticked = MoodPicks(context).ticked()

    // Not paired: nothing to ask Nestor
    if (NestorSettings(context).token() == null) {
        return LightsFace(LightsView.UNPAIRED, store.groups(), forWidget(store.moods(), ticked),
            store.picked(store.groups()), light)
    }
    val status = NestorLink.tool(context, "lights_status", emptyMap())

    // Nestor isn't there: away from home (or it's stopped), so show the lights as last seen
    if (status == null) {
        return LightsFace(LightsView.AWAY, store.groups(), forWidget(store.moods(), ticked),
            store.picked(store.groups()), light)
    }
    val groups = lightGroups(status).ifEmpty { store.groups() }
    val moods = NestorLink.tool(context, "list_moods", emptyMap())?.let { lightMoods(it) } ?: store.moods()
    store.setGroups(groups)
    store.setMoods(moods)
    return LightsFace(LightsView.NORMAL, groups, forWidget(moods, ticked), store.picked(groups), light)
}

// The moods the widget shows: the ones ticked in the Moods list, in tick order (or the first saved ones)
private fun forWidget(moods: List<LightMood>, ticked: List<String>): List<LightMood> {
    return widgetMoods(moods.map { it.name }, ticked).mapNotNull { name -> moods.firstOrNull { it.name == name } }
}

// Redraw the lights widget with fresh data (when Nestor is found or lost, and after each tap)
suspend fun refreshLightsWidget(context: Context) {
    refresh(context, LightsWidget())
}

// The Lights widget
class LightsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact  // redraw at the widget's real size, which picks its layout

    // Draw the lights, loading them again whenever the widget is refreshed (like after a tap)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = loadLights(context)
        val start = refreshesOf(context, id)
        val pair = openDatebook(context, ROUTE_SETTINGS_NESTOR)
        provideContent {
            val refreshes = currentState(REFRESHES) ?: 0
            val face by produceState(first, refreshes) {
                // The first face is already loaded; load again after each refresh
                if (refreshes != start) {
                    value = loadLights(context)
                }
            }
            LightsContent(face, pair)
        }
    }
}

// Lets Android place the Lights widget
class LightsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LightsWidget()
}

// A tap on the lights widget: carry it out on the widget at once, then send it to Nestor and read the lights again
class LightsAction : ActionCallback {
    // Work out the change and Nestor's tool for it, then redraw before and after Nestor carries it out
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val store = LightsStore(context)
        val groups = store.groups()
        val key = parameters[GROUP] ?: store.picked(groups)
        val group = groups.firstOrNull { it.key == key } ?: LightGroup(key, false, 50, WHITES_END / 2)
        val value = parameters[VALUE] ?: 0

        // Picking a group only changes where colours and moods go
        if (parameters[ACTION] == "pick") {
            store.setPicked(key)
            refreshLightsWidget(context)
            return
        }
        val anyOn = groups.any { it.on }
        val mood = store.moods().firstOrNull { it.name == parameters[MOOD] }

        // The tool call, and the groups as they'll look once it's done
        val (tool, input, changed) = when (parameters[ACTION]) {
            "power" -> Triple("set_lights", setLightsInput(key, if (group.on) "off" else "on"),
                groups.map { if (it.key == key) it.copy(on = !group.on) else it })
            "all" -> Triple("set_lights", setLightsInput(ALL_LIGHTS, if (anyOn) "off" else "on"),
                groups.map { it.copy(on = !anyOn) })
            "level" -> Triple("set_lights", setLightsInput(key, "on", brightness = value),
                groups.map { if (it.key == key) it.copy(on = true, level = value, mood = "") else it })
            "colour" -> Triple("set_lights", colourInput(key, value),
                groups.map { if (it.key == key) it.copy(on = true, position = value, mood = "") else it })
            "mood" -> Triple("use_mood", mood?.let { moodInput(it, key, group.position) } ?: return,
                groups.map { if (it.key == key) it.copy(on = true, mood = mood.name) else it })
            else -> return
        }
        store.setGroups(changed)
        refreshLightsWidget(context)

        // Nestor didn't take it (away, or stopped): keep the lights as they were
        if (NestorLink.tool(context, tool, input) == null) {
            store.setGroups(groups)
        } else {
            delay(SETTLE_MILLIS)
        }
        refreshLightsWidget(context)
    }
}

// An action that runs a lights tap
private fun lightsTap(action: String, group: String? = null, value: Int? = null, mood: String? = null): Action {
    val list = mutableListOf<ActionParameters.Pair<out Any>>(ACTION to action)
    group?.let { list.add(GROUP to it) }  // only when the tap is for one group
    value?.let { list.add(VALUE to it) }  // a brightness or a spot on the colour bar
    mood?.let { list.add(MOOD to it) }  // only for a mood
    return actionRunCallback<LightsAction>(actionParametersOf(*list.toTypedArray()))
}

// The colour a group's lamp shows, or null when it's off
private fun lampOf(group: LightGroup): Int? {
    return if (group.on) colourAt(group.position) else null
}

// Every picture the lights widget needs at a size: the ribbons tinted by the colour the lights show (the picked
// group's when it's on, else the first lit group's), each group's power button and brightness bar, and the colour bar
private fun lightsPictures(context: Context, face: LightsFace, widthDp: Float, heightDp: Float,
    shape: WidgetShape): Map<String, Bitmap> {
    val live = face.view == LightsView.NORMAL
    val lamp = if (live) face.groups.firstOrNull { it.key == face.picked && it.on }?.let { lampOf(it) }
        ?: face.groups.firstNotNullOfOrNull { lampOf(it) } else null
    val glass = glassColour(face.light, if (live) 0.55f else 0.72f)
    val pictures = mutableMapOf("scene" to sceneBitmap(context, Scene.RIBBONS, pictureLight(face.light), widthDp,
        heightDp, SceneStyle(frosted = false, grey = true, lamp = lamp, glass = glass)))
    val (orbSize, glow) = orbSizeFor(shape)
    val barWidth = (widthDp - 24f - 16f - 48f - 8f - 104f - 8f).coerceAtLeast(40f)

    // Each group's power button, and its brightness bar on the card layouts
    for (group in face.groups) {
        val groupLamp = if (live) lampOf(group) else null
        pictures["orb:${group.key}"] = orbBitmap(context, orbSize, glow, groupLamp)

        // Only the card layouts have bars
        if (shape == WidgetShape.WIDE || shape == WidgetShape.BIG) {
            pictures["bar:${group.key}"] = barBitmap(context, barWidth, 30f, intArrayOf(0x14FFFFFF,
                groupLamp ?: 0x33FFFFFF), null, group.level / 100f, marks = true)
        }
    }
    val picked = face.groups.firstOrNull { it.key == face.picked }

    // The colour bar only fits at 4 by 3
    if (shape == WidgetShape.BIG && picked != null) {
        val (paint, stops) = colourBarPaint()
        val colours = if (live) paint else paint.map { greyOf(it) }.toIntArray()  // greyed while away
        pictures["colours"] = barBitmap(context, widthDp - 24f, 34f, colours, stops, picked.position / 100f,
            marks = false)
    }
    return pictures
}

// A power button's size and glow (dp) for a layout: big on the 2 by 2, smaller elsewhere
private fun orbSizeFor(shape: WidgetShape): Pair<Float, Float> {
    return if (shape == WidgetShape.SMALL) Pair(56f, 6f) else Pair(40f, 4f)
}

// The widget's face: the tinted ribbons, then the layout for its size, with the Away badge or the pairing panel on top
@Composable
private fun LightsContent(face: LightsFace, pair: Action) {
    val context = LocalContext.current
    val size = LocalSize.current
    val live = face.view == LightsView.NORMAL
    val shape = shapeFor(size.width.value, size.height.value)
    val pictures = rememberPictures(size, face) { lightsPictures(context, face, size.width.value, size.height.value,
        shape) }
    val scene = pictures["scene"]
    Box(GlanceModifier.fillMaxSize()) {
        // The tinted ribbons once they're painted, plain glass before
        if (scene == null) {
            Box(GlanceModifier.fillMaxSize().background(Color(glassColour(face.light, 0.9f))).cornerRadius(26.dp)) {}
        } else {
            Image(ImageProvider(scene), null, GlanceModifier.fillMaxSize(), ContentScale.FillBounds)
        }

        // Before pairing there's only the pairing panel; otherwise the lights in the layout for the size
        if (face.view == LightsView.UNPAIRED) {
            PairPanel(pair)
        } else {
            when (shape) {
                WidgetShape.SMALL -> LightsSmall(face, live, pictures)
                WidgetShape.STRIP -> LightsStrip(face, live, pictures)
                WidgetShape.WIDE -> LightsCards(face, live, pictures, full = false)
                WidgetShape.BIG -> LightsCards(face, live, pictures, full = true)
            }
        }

        // Away from home, the lights dimmed with a badge over them
        if (face.view == LightsView.AWAY) {
            Box(GlanceModifier.fillMaxSize().background(Color(0x8C0A1428)).cornerRadius(26.dp)) {}
            AwayBadge()
        }
    }
}

// The pairing panel: what the widget needs, and a button that opens Datebook's Nestor settings
@Composable
private fun PairPanel(pair: Action) {
    Column(GlanceModifier.fillMaxSize().padding(16.dp).clickable(pair), horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically) {
        Text("Lights", style = TextStyle(color = ColorProvider(INK), fontWeight = FontWeight.Bold, fontSize = 16.sp))
        Text("Pair Datebook with Nestor to run your lights from here.", modifier = GlanceModifier.padding(vertical = 6.dp),
            style = TextStyle(color = ColorProvider(MUTED), fontSize = 13.sp, textAlign = TextAlign.Center))
        GelButton("Pair with Nestor", pair)
    }
}

// The badge over the lights while away from home
@Composable
private fun AwayBadge() {
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(GlanceModifier.background(Color(0xDB0C1836)).cornerRadius(20.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(R.drawable.ic_w_home), null, GlanceModifier.size(20.dp),
                colorFilter = ColorFilter.tint(ColorProvider(Color(0xFF9FD8FF))))
            Spacer(GlanceModifier.width(10.dp))
            Column {
                Text("Away from home", style = TextStyle(color = ColorProvider(INK), fontWeight = FontWeight.Bold,
                    fontSize = 14.sp))
                Text("As you left them · works again on home Wi-Fi", style = TextStyle(color = ColorProvider(MUTED),
                    fontSize = 12.sp))
            }
        }
    }
}

// The aqua gel button (All on or off, Pair with Nestor)
@Composable
private fun GelButton(label: String, action: Action?, modifier: GlanceModifier = GlanceModifier) {
    val tap = if (action == null) modifier else modifier.clickable(action)
    Box(tap.height(40.dp).background(ImageProvider(R.drawable.w_gel_button)).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center) {
        Text(label, style = TextStyle(color = ColorProvider(Color.White), fontWeight = FontWeight.Bold, fontSize = 13.sp))
    }
}

// A group's power button, glowing in its colour while on (taps only while home)
@Composable
private fun PowerOrb(group: LightGroup, live: Boolean, pictures: Map<String, Bitmap>, shape: WidgetShape) {
    val (sizeDp, glowDp) = orbSizeFor(shape)
    val modifier = GlanceModifier.size((sizeDp + glowDp * 2).dp)
    val orb = pictures["orb:${group.key}"]
    val tap = if (live) modifier.clickable(lightsTap("power", group.key)) else modifier

    // The button once it's painted, an empty spot before
    if (orb == null) {
        Box(tap) {}
    } else {
        Image(ImageProvider(orb), "${groupLabel(group.key)} power", tap, ContentScale.Fit)
    }
}

// The All on / All off button, or the same label without a tap while away
@Composable
private fun AllButton(face: LightsFace, live: Boolean, modifier: GlanceModifier = GlanceModifier) {
    GelButton(if (face.groups.any { it.on }) "All off" else "All on", if (live) lightsTap("all") else null, modifier)
}

// 2 by 2: a big power button for each of the first two groups with its name, and All on or off under them
@Composable
private fun LightsSmall(face: LightsFace, live: Boolean, pictures: Map<String, Bitmap>) {
    val ink = if (live) INK else MUTED
    Column(GlanceModifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(GlanceModifier.fillMaxWidth().defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically) {
            // Each of the first two groups
            for (group in face.groups.take(2)) {
                Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    PowerOrb(group, live, pictures, WidgetShape.SMALL)
                    Text(groupLabel(group.key), maxLines = 1, style = TextStyle(color = ColorProvider(ink),
                        fontWeight = FontWeight.Medium, fontSize = 13.sp))
                    Text(if (group.on) "${group.level}%" else "Off", style = TextStyle(color = ColorProvider(FADED),
                        fontSize = 11.sp))
                }
            }
        }
        AllButton(face, live, GlanceModifier.fillMaxWidth())
    }
}

// 4 by 1: a power button, name and state for each of the first two groups, and All on or off
@Composable
private fun LightsStrip(face: LightsFace, live: Boolean, pictures: Map<String, Bitmap>) {
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // Each of the first two groups
        for (group in face.groups.take(2)) {
            PowerOrb(group, live, pictures, WidgetShape.STRIP)
            Spacer(GlanceModifier.width(6.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(groupLabel(group.key), maxLines = 1, style = TextStyle(color = ColorProvider(if (live) INK else
                    MUTED), fontWeight = FontWeight.Medium, fontSize = 14.sp))
                Text(groupStatus(group), maxLines = 1, style = TextStyle(color = ColorProvider(MUTED), fontSize = 12.sp))
            }
        }
        AllButton(face, live)
    }
}

// 4 by 2 and bigger: a header with All on or off, a card per group (power, name, brightness bar), and at 4 by 3 the
// colour bar and the saved moods for the picked group
@Composable
private fun LightsCards(face: LightsFace, live: Boolean, pictures: Map<String, Bitmap>, full: Boolean) {
    val picked = face.groups.firstOrNull { it.key == face.picked }
    Column(GlanceModifier.fillMaxSize().padding(12.dp)) {
        Row(GlanceModifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Text("Lights", style = TextStyle(color = ColorProvider(INK), fontWeight = FontWeight.Bold, fontSize = 16.sp))
                Text("Tap a spot on a bar to set it", maxLines = 1, style = TextStyle(color = ColorProvider(MUTED),
                    fontSize = 12.sp))
            }
            AllButton(face, live)
        }

        Column(GlanceModifier.fillMaxWidth()) {
            // Each group's card (up to three)
            for (group in face.groups.take(3)) {
                Spacer(GlanceModifier.height(8.dp))
                GroupCard(group, live, group.key == face.picked && face.groups.size > 1, pictures)
            }
        }

        // The colour bar and moods only fit at 4 by 3, for a picked group
        if (full && picked != null) {
            Column(GlanceModifier.fillMaxWidth()) {
                Spacer(GlanceModifier.height(10.dp))
                ColourBar(picked, live, pictures["colours"])
                Spacer(GlanceModifier.height(8.dp))
                MoodRow(face, picked, live)
            }
        }
    }
}

// One group's card: its power button, its name and state (a tap picks it for colours and moods) and its brightness
// bar, tapped in tenths
@Composable
private fun GroupCard(group: LightGroup, live: Boolean, picked: Boolean, pictures: Map<String, Bitmap>) {
    val bar = pictures["bar:${group.key}"]
    val card = if (picked) R.drawable.w_frost_card_picked else R.drawable.w_frost_card
    Row(GlanceModifier.fillMaxWidth().background(ImageProvider(card)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PowerOrb(group, live, pictures, WidgetShape.WIDE)
        Spacer(GlanceModifier.width(8.dp))
        val name = GlanceModifier.width(104.dp)
        Column(if (live) name.clickable(lightsTap("pick", group.key)) else name) {
            Text(groupLabel(group.key), maxLines = 1, style = TextStyle(color = ColorProvider(if (live) INK else MUTED),
                fontWeight = FontWeight.Medium, fontSize = 15.sp))
            Text(groupStatus(group), maxLines = 1, style = TextStyle(color = ColorProvider(MUTED), fontSize = 12.sp))
        }
        Spacer(GlanceModifier.width(8.dp))
        Box(GlanceModifier.defaultWeight().height(30.dp)) {
            // The bar once it's painted
            if (bar != null) {
                Image(ImageProvider(bar), "${groupLabel(group.key)} brightness", GlanceModifier.fillMaxSize(),
                    ContentScale.FillBounds)
            }

            // Ten tap spots, one per tenth of the bar (none while away)
            if (live) {
                Row(GlanceModifier.fillMaxSize()) {
                    // Each tenth sets that brightness
                    for (tenth in 1..10) {
                        Box(GlanceModifier.defaultWeight().fillMaxHeight().clickable(lightsTap("level", group.key,
                            tenth * 10))) {}
                    }
                }
            }
        }
    }
}

// The colour bar for the picked group, tapped in twentieths (two rows of ten tap spots, since a row holds ten)
@Composable
private fun ColourBar(group: LightGroup, live: Boolean, bar: Bitmap?) {
    Box(GlanceModifier.fillMaxWidth().height(34.dp)) {
        // The bar once it's painted
        if (bar != null) {
            Image(ImageProvider(bar), "Colour", GlanceModifier.fillMaxSize(), ContentScale.FillBounds)
        }

        // The tap spots, only while home
        if (live) {
            Row(GlanceModifier.fillMaxSize()) {
                // The bar's left and right halves
                for (half in 0..1) {
                    Row(GlanceModifier.defaultWeight().fillMaxHeight()) {
                        // Each twentieth picks the colour in its middle
                        for (spot in 0 until 10) {
                            val position = (half * 10 + spot) * 5 + 2
                            Box(GlanceModifier.defaultWeight().fillMaxHeight().clickable(lightsTap("colour", group.key,
                                position))) {}
                        }
                    }
                }
            }
        }
    }
}

// The saved moods (up to two, as ticked in the Moods list) for the picked group, and which group colours and moods
// go to
@Composable
private fun MoodRow(face: LightsFace, picked: LightGroup, live: Boolean) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Each of the first two saved moods
        for (mood in face.moods.take(2)) {
            val chip = GlanceModifier.height(44.dp).background(ImageProvider(R.drawable.w_glass_chip))
                .padding(start = 8.dp, end = 14.dp)
            Row(if (live) chip.clickable(lightsTap("mood", picked.key, mood = mood.name)) else chip,
                verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(R.drawable.w_mood_dot), null, GlanceModifier.size(26.dp))
                Spacer(GlanceModifier.width(8.dp))
                Text(mood.name, maxLines = 1, style = TextStyle(color = ColorProvider(INK), fontWeight = FontWeight.Medium,
                    fontSize = 14.sp))
            }
            Spacer(GlanceModifier.width(8.dp))
        }
        Text("Colour and moods go to ${groupLabel(picked.key)}", maxLines = 2, modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(color = ColorProvider(MUTED), fontSize = 12.sp))
    }
}
