// Datebook's home-screen widgets in the app's Aero look, each on its own scene for the light outside: Next trains
// (the lakeside city, with the saved trip, the train that just left and the next 3 in glass bubbles, and ⇄) and
// Lists at a glance (frosted dewdrop, with glass tiles for packages, the next bill and the next assignment); the Lights
// widget is in LightsWidget.kt. Each picks a layout for its size (2 by 2, 4 by 1, 4 by 2, 4 by 3). Also the jobs that
// keep them fresh: every 15 minutes (which also checks notification access) and at each train's departure (every 5
// minutes in the half hour before it). Tapping a train opens the NJ Transit app
package io.github.adenkushnir.datebook.widgets
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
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
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.adenkushnir.datebook.AppGraph
import io.github.adenkushnir.datebook.MainActivity
import io.github.adenkushnir.datebook.R
import io.github.adenkushnir.datebook.ROUTE_LISTS
import io.github.adenkushnir.datebook.ROUTE_SETTINGS_FLIGHTS
import io.github.adenkushnir.datebook.alerts.checkNotificationAccess
import io.github.adenkushnir.datebook.data.KIND_ASSIGNMENT
import io.github.adenkushnir.datebook.data.KIND_DUE
import io.github.adenkushnir.datebook.email.EXTRA_OPEN_ROUTE
import io.github.adenkushnir.datebook.lists.LIST_BILLS
import io.github.adenkushnir.datebook.lists.LIST_PACKAGES
import io.github.adenkushnir.datebook.lists.LIST_DUE
import io.github.adenkushnir.datebook.lists.PackageStore
import io.github.adenkushnir.datebook.scenery.Scene
import io.github.adenkushnir.datebook.scenery.SceneLight
import io.github.adenkushnir.datebook.trains.TrainBoard
import io.github.adenkushnir.datebook.trains.nextTrains
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
const val EXTRA_OPEN_LIST = "io.github.adenkushnir.datebook.OPEN_LIST"
private const val REFRESH_WORK = "datebook-widgets"
private const val TRAIN_TICK_WORK = "datebook-widget-trains"
private const val MIN_TICK_MILLIS = 60_000L
private const val NJT_APP = "com.njtransit.njtapp"
internal val REFRESHES = intPreferencesKey("refreshes")  // bumped to make an open widget load its data again
private val INK = Color(0xFFEEF5FF)
private val MUTED = Color(0xFFB4C6E0)
private val ON_TIME = Color(0xFF8EDB6E)
private val LATE = Color(0xFFFFBE6A)
private val CANCELLED_INK = Color(0xFFFFB4AB)
private val CANCELLED_GLASS = Color(0xB86E181E)

// An action that opens Datebook, at a page when one is given (and a list when one is given)
internal fun openDatebook(context: Context, route: String? = null, list: String? = null): Action {
    val intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .setData(Uri.parse("datebook://open/${route ?: "home"}/${list ?: ""}"))  // keeps each button's intent apart
    route?.let { intent.putExtra(EXTRA_OPEN_ROUTE, it) }  // only when a page was asked for
    list?.let { intent.putExtra(EXTRA_OPEN_LIST, it) }  // only when a list was asked for
    return actionStartActivity(intent)
}

// An action that opens the NJ Transit app, or its Play Store page when it isn't installed
private fun openNjTransit(context: Context): Action {
    val app = context.packageManager.getLaunchIntentForPackage(NJT_APP)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$NJT_APP"))
    return actionStartActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// How many times a widget has been asked to load again, when its content starts
internal suspend fun refreshesOf(context: Context, id: GlanceId): Int {
    return getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, id)[REFRESHES] ?: 0
}

// Redraw every copy of a widget with fresh data, even one still open from a recent tap (Glance only recomposes an
// open widget, so its content watches a counter and loads again when it goes up)
internal suspend fun refresh(context: Context, widget: GlanceAppWidget) {
    val ids = GlanceAppWidgetManager(context).getGlanceIds(widget.javaClass)

    // Bump each copy's counter, then redraw it
    for (id in ids) {
        updateAppWidgetState(context, id) { it[REFRESHES] = (it[REFRESHES] ?: 0) + 1 }
        widget.update(context, id)
    }
}

// A widget's pictures, painted off the main thread (where Glance composes) and kept until new ones are ready
@Composable
internal fun rememberPictures(vararg keys: Any?, paint: () -> Map<String, Bitmap>): Map<String, Bitmap> {
    val pictures by produceState(emptyMap<String, Bitmap>(), *keys) {
        value = withContext(Dispatchers.Default) { paint() }
    }
    return pictures
}

// A widget's scene filling it, painted for its size (the glass colour until it's ready)
@Composable
private fun SceneFill(scene: Scene, light: SceneLight, style: SceneStyle) {
    val context = LocalContext.current
    val size = LocalSize.current
    val pictures = rememberPictures(size, scene, light, style) {
        mapOf("scene" to sceneBitmap(context, scene, pictureLight(light), size.width.value, size.height.value, style))
    }
    val picture = pictures["scene"]

    // The picture once it's painted, plain glass before
    if (picture == null) {
        Box(GlanceModifier.fillMaxSize().background(Color(glassColour(light, 0.9f))).cornerRadius(26.dp)) {}
    } else {
        Image(ImageProvider(picture), null, GlanceModifier.fillMaxSize(), ContentScale.FillBounds)
    }
}

// Plain widget text in one colour
private fun ink(colour: Color, sizeSp: Float, weight: FontWeight = FontWeight.Normal): TextStyle {
    return TextStyle(color = ColorProvider(colour), fontSize = sizeSp.sp, fontWeight = weight)
}

// The Next trains widget
class TrainsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact  // redraw at the widget's real size, which picks its layout

    // Draw the saved trip's board, loading it again whenever the widget is refreshed (like after ⇄)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = loadTrains(context)
        val start = refreshesOf(context, id)
        val pickTrip = openDatebook(context, ROUTE_SETTINGS_FLIGHTS)
        val njTransit = openNjTransit(context)
        provideContent {
            val refreshes = currentState(REFRESHES) ?: 0
            val face by produceState(first, refreshes) {
                // The first board is already loaded; load again after each refresh
                if (refreshes != start) {
                    value = loadTrains(context)
                }
            }
            TrainsContent(face, pickTrip, njTransit)
        }
    }
}

// The trains widget's board (null without a trip) and the light outside
data class TrainsFace(val board: TrainBoard?, val light: SceneLight)

// The saved trip's board (null without a trip), booking the next redraw: every 5 minutes in the half hour before the
// next train, else half an hour before it
private suspend fun loadTrains(context: Context): TrainsFace {
    val graph = AppGraph.get(context)
    val light = lightNow(context)
    val trip = graph.trainSettings.trip() ?: return TrainsFace(null, light)
    val board = withContext(Dispatchers.IO) { nextTrains(graph, trip.first, trip.second) }
    val tick = nextTickAt(board.nextDeparture, System.currentTimeMillis())

    // Come back when the board will have changed
    if (tick > 0) {
        bookTrainTick(context, tick)
    }
    return TrainsFace(board, light)
}

// The trains widget's face: the lakeside city for the light outside, then the layout for its size; without a trip,
// a glass panel that opens Datebook's trip setting
@Composable
private fun TrainsContent(face: TrainsFace, pickTrip: Action, njTransit: Action) {
    val size = LocalSize.current
    val board = face.board
    val glass = Color(glassColour(face.light, 0.7f))
    Box(GlanceModifier.fillMaxSize()) {
        SceneFill(Scene.LAKE, face.light, SceneStyle(frosted = false, focusY = 0.46f))

        // Without a trip there's nothing to show yet; with one, the layout for the size
        if (board == null) {
            NoTripPanel(glass, pickTrip)
        } else {
            when (shapeFor(size.width.value, size.height.value)) {
                WidgetShape.SMALL -> TrainsSmall(board, glass, njTransit)
                WidgetShape.STRIP -> TrainsStrip(board, glass, njTransit)
                WidgetShape.WIDE -> TrainsBoardRows(board, glass, njTransit, big = false)
                WidgetShape.BIG -> TrainsBoardRows(board, glass, njTransit, big = true)
            }
        }
    }
}

// The panel shown before a trip is picked; tapping anywhere opens the trip setting
@Composable
private fun NoTripPanel(glass: Color, pickTrip: Action) {
    Box(GlanceModifier.fillMaxSize().padding(10.dp).clickable(pickTrip), contentAlignment = Alignment.Center) {
        Column(GlanceModifier.background(glass).cornerRadius(20.dp).padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Next trains", style = ink(INK, 16f, FontWeight.Bold))
            Text("Pick your stations and this shows the next trains.", modifier = GlanceModifier.padding(vertical = 6.dp),
                style = TextStyle(color = ColorProvider(Color(0xFFDCE8F5)), fontSize = 13.sp, textAlign = TextAlign.Center))
            Box(GlanceModifier.height(40.dp).background(ImageProvider(R.drawable.w_gel_button))
                .padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text("Pick a trip", style = ink(Color.White, 14f, FontWeight.Bold))
            }
        }
    }
}

// The round glass ⇄ button that flips the trip
@Composable
private fun FlipButton(sizeDp: Int) {
    Box(GlanceModifier.size(sizeDp.dp).background(ImageProvider(R.drawable.w_glass_round))
        .clickable(actionRunCallback<FlipTripAction>()), contentAlignment = Alignment.Center) {
        Image(ImageProvider(R.drawable.ic_w_swap), "Flip the trip", GlanceModifier.size((sizeDp / 2).dp))
    }
}

// The colour a train's status is written in
private fun statusColour(kind: TrainKind): Color {
    // Late, cancelled, gone or on time
    return when (kind) {
        TrainKind.LATE -> LATE
        TrainKind.CANCELLED -> CANCELLED_INK
        TrainKind.LEFT -> MUTED
        TrainKind.ON_TIME -> ON_TIME
    }
}

// 4 by 2 and 4 by 3: the trip in a glass bubble with ⇄, then the train that left (faint) and the next 3, each in its
// own bubble (red when cancelled), spread down the widget; the text is bigger at 4 by 3
@Composable
private fun TrainsBoardRows(board: TrainBoard, glass: Color, njTransit: Action, big: Boolean) {
    Column(GlanceModifier.fillMaxSize().padding(10.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${board.fromName} → ${board.toName}", maxLines = 1, modifier = GlanceModifier.defaultWeight()
                .background(glass).cornerRadius(14.dp).padding(horizontal = 12.dp, vertical = if (big) 11.dp else 9.dp),
                style = ink(INK, if (big) 17f else 15f, FontWeight.Medium))
            Spacer(GlanceModifier.width(8.dp))
            FlipButton(40)
        }
        TrainRows(board, glass, njTransit, big)
    }
}

// The trains under the trip, spread evenly; without trains, why, in one bubble at the bottom
@Composable
private fun ColumnScope.TrainRows(board: TrainBoard, glass: Color, njTransit: Action, big: Boolean) {
    val faint = Color(glass.red, glass.green, glass.blue, 0.45f)
    Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
        Spacer(GlanceModifier.defaultWeight())

        // Without trains, say why (tapping opens NJ Transit)
        if (board.lines.isEmpty()) {
            Column(GlanceModifier.fillMaxWidth().background(glass).cornerRadius(18.dp).padding(horizontal = 16.dp,
                vertical = 12.dp).clickable(njTransit)) {
                Text(board.note.ifBlank { "No trains found right now." }.removeSuffix("."), style = ink(INK, 16f,
                    FontWeight.Medium))
                Text("Tap to open NJ Transit.", style = ink(MUTED, 13f))
            }
            return@Column
        }

        // The train that just left, faint
        if (board.last.isNotBlank()) {
            TrainRow(trainParts(board.last), faint, njTransit, big, faded = true)
            Spacer(GlanceModifier.defaultWeight())
        }

        // Each of the next trains
        for (line in board.lines) {
            val parts = trainParts(line)
            TrainRow(parts, if (parts.kind == TrainKind.CANCELLED) CANCELLED_GLASS else glass, njTransit, big)
            Spacer(GlanceModifier.defaultWeight())
        }
    }
}

// One train in its bubble: the time, the track and the status
@Composable
private fun TrainRow(parts: TrainParts, glass: Color, njTransit: Action, big: Boolean, faded: Boolean = false) {
    val cancelled = parts.kind == TrainKind.CANCELLED
    val timeSize = if (faded) (if (big) 16f else 14f) else if (big) 24f else 18f
    val subSize = if (big) 16f else 14f
    Row(GlanceModifier.fillMaxWidth().background(glass).cornerRadius(14.dp).padding(horizontal = 12.dp,
        vertical = if (big) 8.dp else 4.dp).clickable(njTransit), verticalAlignment = Alignment.CenterVertically) {
        Text(parts.time, maxLines = 1, modifier = GlanceModifier.width(if (big) 112.dp else 84.dp),
            style = TextStyle(color = ColorProvider(if (faded) MUTED else if (cancelled) CANCELLED_INK else INK),
                fontSize = timeSize.sp, fontWeight = if (faded) FontWeight.Normal else FontWeight.Medium,
                textDecoration = if (cancelled) TextDecoration.LineThrough else TextDecoration.None))
        Text(parts.track, maxLines = 1, modifier = GlanceModifier.defaultWeight(), style = ink(MUTED, subSize))
        Text(parts.status, maxLines = 1, style = ink(statusColour(parts.kind), subSize,
            if (faded) FontWeight.Normal else FontWeight.Bold))
    }
}

// 2 by 2: the trip shortened ("NB → NY Penn") with ⇄, and the next 3 trains' times and status
@Composable
private fun TrainsSmall(board: TrainBoard, glass: Color, njTransit: Action) {
    Column(GlanceModifier.fillMaxSize().padding(8.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${shortStation(board.fromName)} → ${shortStation(board.toName)}", maxLines = 1,
                modifier = GlanceModifier.defaultWeight().background(glass).cornerRadius(12.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp), style = ink(INK, 13f, FontWeight.Medium))
            Spacer(GlanceModifier.width(6.dp))
            FlipButton(36)
        }
        Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
            Spacer(GlanceModifier.defaultWeight())

            // Without trains, the reason in short
            if (board.lines.isEmpty()) {
                Text("No trains right now", modifier = GlanceModifier.fillMaxWidth().background(glass).cornerRadius(12.dp)
                    .padding(10.dp).clickable(njTransit), style = ink(INK, 13f))
            }

            // Each of the next trains, time and status
            for (line in board.lines) {
                val parts = trainParts(line)
                val cancelled = parts.kind == TrainKind.CANCELLED
                Row(GlanceModifier.fillMaxWidth().background(if (cancelled) CANCELLED_GLASS else glass)
                    .cornerRadius(12.dp).padding(horizontal = 10.dp, vertical = 5.dp).clickable(njTransit),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(shortTime(parts.time), modifier = GlanceModifier.defaultWeight(), style = TextStyle(
                        color = ColorProvider(if (cancelled) CANCELLED_INK else INK), fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (cancelled) TextDecoration.LineThrough else TextDecoration.None))
                    Text(shortStatus(parts.status), style = ink(statusColour(parts.kind), 13f, FontWeight.Medium))
                }
                Spacer(GlanceModifier.defaultWeight())
            }
        }
    }
}

// 4 by 1: the next train (time, track, status) and the one after, with ⇄
@Composable
private fun TrainsStrip(board: TrainBoard, glass: Color, njTransit: Action) {
    val next = board.lines.firstOrNull()?.let { trainParts(it) }
    val after = board.lines.getOrNull(1)?.let { trainParts(it) }
    Row(GlanceModifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight().background(if (next?.kind == TrainKind.CANCELLED) CANCELLED_GLASS else
            glass).cornerRadius(16.dp).padding(horizontal = 12.dp, vertical = 8.dp).clickable(njTransit)) {
            Text("${shortStation(board.fromName)} → ${shortStation(board.toName)}", style = ink(MUTED, 12f))

            // The next train, or why there's none
            if (next == null) {
                Text(board.note.ifBlank { "No trains found right now." }, maxLines = 1, style = ink(INK, 15f))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(next.time, style = ink(INK, 18f, FontWeight.Medium))
                    Spacer(GlanceModifier.width(8.dp))
                    Text(next.track, style = ink(MUTED, 13f))
                    Spacer(GlanceModifier.width(8.dp))
                    Text(next.status, style = ink(statusColour(next.kind), 13f, FontWeight.Bold))
                    Text(after?.let { " · then ${shortTime(it.time)}" }.orEmpty(), maxLines = 1, style = ink(MUTED, 13f))
                }
            }
        }
        Spacer(GlanceModifier.width(8.dp))
        FlipButton(40)
    }
}

// ⇄ on the trains widget: flip the saved trip and redraw
class FlipTripAction : ActionCallback {
    // Swap the trip's stations, then update every trains widget
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val settings = AppGraph.get(context).trainSettings
        val trip = settings.trip() ?: return
        settings.setTrip(trip.second, trip.first)
        refresh(context, TrainsWidget())
    }
}

// The Lists at a glance widget
class ListsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact  // redraw at the widget's real size, which picks its layout

    // Draw the rows, loading them again whenever the widget is refreshed (like after Paid on a notification)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = loadLists(context)
        val start = refreshesOf(context, id)
        val opens = listOf(LIST_PACKAGES, LIST_BILLS, LIST_DUE).associateWith { openDatebook(context, ROUTE_LISTS, it) }
        provideContent {
            val refreshes = currentState(REFRESHES) ?: 0
            val face by produceState(first, refreshes) {
                // The first rows are already loaded; load again after each refresh
                if (refreshes != start) {
                    value = loadLists(context)
                }
            }
            ListsContent(face, opens, opens.getValue(LIST_PACKAGES))
        }
    }
}

// The Lists widget's rows and the light outside
data class ListsFace(val rows: List<GlanceRow>, val light: SceneLight)

// The widget's rows from the packages on the way, open bills and open assignments
private suspend fun loadLists(context: Context): ListsFace {
    val dao = AppGraph.get(context).dao
    val store = PackageStore(context)
    val received = store.received()
    val packages = dao.watchPackages().first().filter { it.id !in received }
    return ListsFace(glanceRows(packages, dao.openFollowUps(KIND_DUE), dao.openFollowUps(KIND_ASSIGNMENT),
        LocalDate.now(), store.noDay()), lightNow(context))
}

// A list's icon and its colour, like the Lists tab's segments
private fun listIcon(list: String): Pair<Int, Color> {
    // Packages, bills or assignments
    return when (list) {
        LIST_PACKAGES -> Pair(R.drawable.ic_w_package, Color(0xFF0A6FC0))
        LIST_BILLS -> Pair(R.drawable.ic_w_bill, Color(0xFF3A961C))
        else -> Pair(R.drawable.ic_w_book, Color(0xFF0A98B0))
    }
}

// A list's icon on a glossy glass tile
@Composable
private fun GlassTile(icon: Int, colour: Color, sizeDp: Int) {
    Box(GlanceModifier.size(sizeDp.dp).background(ImageProvider(R.drawable.w_glass_tile)),
        contentAlignment = Alignment.Center) {
        Image(ImageProvider(icon), null, GlanceModifier.size((sizeDp * 0.55f).dp),
            colorFilter = ColorFilter.tint(ColorProvider(colour)))
    }
}

// A row's chip: orange gel when it's due soon or late, aqua otherwise
@Composable
private fun ListChip(chip: String) {
    val gel = if (isUrgentChip(chip)) R.drawable.w_chip_warn else R.drawable.w_chip_blue
    Text(chip, maxLines = 1, modifier = GlanceModifier.background(ImageProvider(gel)).padding(horizontal = 10.dp,
        vertical = 3.dp), style = ink(Color.White, 12f, FontWeight.Bold))
}

// The Lists widget's face: frosted dewdrop glass for the light outside, then the layout for its size; with nothing on
// the lists, "All clear"
@Composable
private fun ListsContent(face: ListsFace, opens: Map<String, Action>, openLists: Action) {
    val size = LocalSize.current
    val shape = shapeFor(size.width.value, size.height.value)
    val tap = if (shape == WidgetShape.STRIP) openListsCard(LocalContext.current) else openLists  // 4x1 opens up
    Box(GlanceModifier.fillMaxSize().clickable(tap)) {
        SceneFill(Scene.DEW, face.light, SceneStyle(frosted = true, glass = glassColour(face.light, 0.78f)))

        // Nothing to show, or the layout for the size
        if (face.rows.isEmpty()) {
            AllClear()
        } else {
            when (shape) {
                WidgetShape.SMALL -> ListsSmall(face.rows, opens)
                WidgetShape.STRIP -> ListsStrip(face.rows, tap)
                WidgetShape.WIDE -> ListsRows(face.rows, opens, big = false)
                WidgetShape.BIG -> ListsRows(face.rows, opens, big = true)
            }
        }

        // At 4 by 1, a spot on top that opens the card from where the widget sits
        if (shape == WidgetShape.STRIP) {
            ListsCardTapSpot(LocalContext.current)
        }
    }
}

// Every list is empty: a check on a glass tile
@Composable
private fun AllClear() {
    Column(GlanceModifier.fillMaxSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically) {
        GlassTile(R.drawable.ic_w_check, Color(0xFF3A961C), 52)
        Spacer(GlanceModifier.height(8.dp))
        Text("All clear", style = ink(INK, 16f, FontWeight.Medium))
        Text("No packages, bills or assignments right now.", maxLines = 2, style = TextStyle(
            color = ColorProvider(MUTED), fontSize = 13.sp, textAlign = TextAlign.Center))
    }
}

// 4 by 2 and 4 by 3: a title, then one row per list with its glass tile, two lines and a chip, spread down the
// widget; tiles and text are bigger at 4 by 3
@Composable
private fun ListsRows(rows: List<GlanceRow>, opens: Map<String, Action>, big: Boolean) {
    Column(GlanceModifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)) {
        Text("Datebook lists", style = ink(MUTED, if (big) 15f else 13f, FontWeight.Medium))
        Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
            Spacer(GlanceModifier.defaultWeight())

            // One row per list, with even space around them
            for (row in rows) {
                val (icon, colour) = listIcon(row.list)
                Row(GlanceModifier.fillMaxWidth().clickable(opens.getValue(row.list)),
                    verticalAlignment = Alignment.CenterVertically) {
                    GlassTile(icon, colour, if (big) 54 else 40)
                    Spacer(GlanceModifier.width(12.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        Text(row.main, maxLines = 1, style = ink(INK, if (big) 18f else 15f, FontWeight.Medium))
                        Text(row.sub, maxLines = 1, style = ink(if (row.chip == "Late") LATE else MUTED,
                            if (big) 15f else 13f))
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    ListChip(row.chip)
                }
                Spacer(GlanceModifier.defaultWeight())
            }
        }
    }
}

// 2 by 2: one short line per list with a small tile, and its chip's words under it
@Composable
private fun ListsSmall(rows: List<GlanceRow>, opens: Map<String, Action>) {
    Column(GlanceModifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 14.dp)) {
        // Each list, spread down the widget
        for ((index, row) in rows.withIndex()) {
            val (icon, colour) = listIcon(row.list)

            // Room between the rows
            if (index > 0) {
                Spacer(GlanceModifier.defaultWeight())
            }
            Row(GlanceModifier.fillMaxWidth().clickable(opens.getValue(row.list)),
                verticalAlignment = Alignment.CenterVertically) {
                GlassTile(icon, colour, 32)
                Spacer(GlanceModifier.width(10.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Text(row.main.removeSuffix(" on the way"), maxLines = 1, style = ink(INK, 14f, FontWeight.Medium))
                    Text(row.chip, maxLines = 1, style = ink(if (isUrgentChip(row.chip)) LATE else MUTED, 12f))
                }
            }
        }
    }
}

// 4 by 1: the most urgent row, and how many more are on the lists; a tap opens every list over the home screen
@Composable
private fun ListsStrip(rows: List<GlanceRow>, openCard: Action) {
    val row = rows.firstOrNull { isUrgentChip(it.chip) } ?: rows.first()
    val (icon, colour) = listIcon(row.list)
    val more = rows.size - 1
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp).clickable(openCard),
        verticalAlignment = Alignment.CenterVertically) {
        GlassTile(icon, colour, 44)
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(row.main, maxLines = 1, style = ink(INK, 15f, FontWeight.Medium))
            Text(row.sub + if (more > 0) " · $more more on lists" else "", maxLines = 1, style = ink(MUTED, 13f))
        }
        Spacer(GlanceModifier.width(8.dp))
        ListChip(row.chip)
    }
}

// Lets Android place the Next trains widget
class TrainsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrainsWidget()
}

// Lets Android place the Lists at a glance widget
class ListsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ListsWidget()
}

// Redraw every Datebook widget on the home screen (nothing happens when none are placed)
suspend fun updateWidgets(context: Context) {
    refresh(context, TrainsWidget())
    refresh(context, ListsWidget())
    refresh(context, LightsWidget())
}

// Every 15 minutes: check notification access (alerting once if it's off) and refresh the widgets
class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    // Check, then redraw
    override suspend fun doWork(): Result {
        checkNotificationAccess(applicationContext, AppGraph.get(applicationContext).dao)
        updateWidgets(applicationContext)
        return Result.success()
    }
}

// Start the 15-minute widget and access check if it isn't running yet
fun scheduleWidgetRefresh(context: Context) {
    val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(REFRESH_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

// Redraws the trains widget when a train has left
class TrainTickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    // Redraw (which books the next one)
    override suspend fun doWork(): Result {
        refresh(applicationContext, TrainsWidget())
        return Result.success()
    }
}

// Book the trains widget's next redraw for a time (at least a minute away), replacing any booked before
fun bookTrainTick(context: Context, atMillis: Long) {
    val delay = maxOf(atMillis - System.currentTimeMillis(), MIN_TICK_MILLIS)
    val request = OneTimeWorkRequestBuilder<TrainTickWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
    WorkManager.getInstance(context).enqueueUniqueWork(TRAIN_TICK_WORK, ExistingWorkPolicy.REPLACE, request)
}
