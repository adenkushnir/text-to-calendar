// The Lists widget opened up: every package, bill and assignment on dark dewdrop glass that grows down from the
// widget's spot over the dimmed, blurred home screen; a circle ticks a thing off (with Undo for a few seconds), its
// words open it in Datebook, and a tap outside folds the card back into the widget
package io.github.adenkushnir.datebook.widgets
import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.action.Action
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.layout.fillMaxSize as fillWidget
import io.github.adenkushnir.datebook.AppGraph
import io.github.adenkushnir.datebook.MainActivity
import io.github.adenkushnir.datebook.R
import io.github.adenkushnir.datebook.ROUTE_LISTS
import io.github.adenkushnir.datebook.data.KIND_ASSIGNMENT
import io.github.adenkushnir.datebook.data.KIND_DUE
import io.github.adenkushnir.datebook.data.finishFollowUp
import io.github.adenkushnir.datebook.email.EXTRA_OPEN_ROUTE
import io.github.adenkushnir.datebook.followups.bookNextFollowUp
import io.github.adenkushnir.datebook.lists.LIST_BILLS
import io.github.adenkushnir.datebook.lists.LIST_PACKAGES
import io.github.adenkushnir.datebook.lists.PackageStore
import io.github.adenkushnir.datebook.scenery.Scene
import io.github.adenkushnir.datebook.scenery.SceneLight
import io.github.adenkushnir.datebook.scenery.rememberSceneLight
import io.github.adenkushnir.datebook.ui.DatebookIcons
import io.github.adenkushnir.datebook.ui.GelButton
import io.github.adenkushnir.datebook.ui.GlassTile
import io.github.adenkushnir.datebook.ui.TILE_AQUA
import io.github.adenkushnir.datebook.ui.TILE_BLUE
import io.github.adenkushnir.datebook.ui.TILE_LEAF
import io.github.adenkushnir.datebook.ui.theme.DatebookTheme
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
private const val UNDO_MILLIS = 4000L
private const val GROW_MILLIS = 350
private const val BLUR_PX = 48
private const val TAP_REQUEST = 7  // keeps the tap spot's PendingIntent apart from others
internal const val EXTRA_SHRINK = "io.github.adenkushnir.datebook.WIDGET_SHRINK"
internal const val SAMSUNG_SHRINK = "hsResizeRatio"  // how much Samsung's home screen shrinks widgets
private const val OPEN_SHARE = 0.66f  // the card opens to about two thirds of the screen
private val CARD_SHAPE = RoundedCornerShape(26.dp)
private val INK = Color(0xFFEEF5FF)
private val MUTED = Color(0xFFB4C6E0)
private val HEAD = Color(0xFF9FD8FF)
private val LATE = Color(0xFFFFBE6A)
private val LINE = Color(0x14FFFFFF)
private val BLUE_CHIP = Brush.linearGradient(listOf(Color(0xFF259BE8), Color(0xFF1CC3D6)))
private val WARN_CHIP = Brush.linearGradient(listOf(Color(0xFFE88A12), Color(0xFFD26F00)))
private val TICKED = Brush.linearGradient(listOf(Color(0xFF46B52A), Color(0xFF2E8F16)))
private val saving = CoroutineScope(SupervisorJob() + Dispatchers.IO)  // ticks are saved even after the card closes

// The intent that opens the card, with how much the home screen shrinks the widget (1 when it doesn't)
private fun cardIntent(context: Context, shrink: Float = 1f): Intent {
    return Intent(context, ListsCardActivity::class.java).setData(Uri.parse("datebook://lists-card"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(EXTRA_SHRINK, shrink)
}

// Where the card sits on the screen (pixels)
data class CardSpot(val left: Float, val top: Float, val width: Float, val height: Float)

// Where the widget really shows, from where Android says it is: Samsung's home screen draws widgets smaller than
// their size (shrink, like 0.83) without saying so in the bounds; and the card never runs past the screen's edge
// (then it keeps the widget's left gap on the right too)
fun cardSpot(left: Int, top: Int, width: Int, height: Int, shrink: Float, screenWidth: Int, margin: Float): CardSpot {
    val shown = width * shrink.coerceIn(0.3f, 1f)
    val gap = left.toFloat().coerceIn(margin, screenWidth / 4f)
    val fits = left >= 0 && left + shown <= screenWidth
    val cardLeft = if (fits) left.toFloat() else gap
    val cardWidth = if (fits) shown else screenWidth - gap * 2
    return CardSpot(cardLeft, top.toFloat(), cardWidth, height * cardWidth / width)
}

// The 4 by 1 widget's tap through Glance: opens the card, but without where the widget sits (the card then opens at
// the top)
internal fun openListsCard(context: Context): Action {
    return actionStartActivity(cardIntent(context))
}

// A see-through spot over the whole 4 by 1 widget that opens the card; made apart from Glance, whose taps can't be
// changed, so Android can add where the widget sits on the screen and the card grows from there
@Composable
internal fun ListsCardTapSpot(context: Context) {
    val shrink = (LocalAppWidgetOptions.current.get(SAMSUNG_SHRINK) as? Number)?.toFloat() ?: 1f  // One UI only
    val tap = PendingIntent.getActivity(context, TAP_REQUEST, cardIntent(context, shrink),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    val views = RemoteViews(context.packageName, R.layout.w_tap_spot)
    views.setOnClickPendingIntent(R.id.w_tap_spot, tap)
    AndroidRemoteViews(views, GlanceModifier.fillWidget())
}

// The opened Lists card's window: see-through over the home screen, which it dims and blurs
class ListsCardActivity : ComponentActivity() {
    // Dim and blur what's behind, then draw the card from the widget's spot
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.45f)

        // Blur the home screen too where Android can
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = BLUR_PX }
        }
        val widget = intent.sourceBounds
        val shrink = intent.getFloatExtra(EXTRA_SHRINK, 1f)
        setContent {
            DatebookTheme {
                ListsCard(widget, shrink) { finish() }
            }
        }
    }
}

// Every open thing on the lists, by list
private suspend fun loadSections(context: Context): List<OpenSection> = withContext(Dispatchers.IO) {
    val dao = AppGraph.get(context).dao
    val store = PackageStore(context)
    val received = store.received()
    val packages = dao.watchPackages().first().filter { it.id !in received }
    openSections(packages, dao.openFollowUps(KIND_DUE), dao.openFollowUps(KIND_ASSIGNMENT), LocalDate.now(),
        store.noDay())
}

// Save a ticked thing (a package as received, a bill as paid, an assignment as handed in) and redraw the widgets
private suspend fun saveTick(context: Context, item: OpenItem) {
    // Packages are kept apart; bills and assignments are follow-ups
    if (item.list == LIST_PACKAGES) {
        PackageStore(context).markReceived(item.id)
    } else {
        finishFollowUp(AppGraph.get(context).dao, item.id)
        bookNextFollowUp(context)
    }
    updateWidgets(context)
}

// Open a thing in Datebook: a package's plan card, or the list a bill or assignment is on (Packages for none)
private fun openInDatebook(context: Context, item: OpenItem?) {
    val intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    // A package opens its card; the rest open their list
    if (item?.list == LIST_PACKAGES) {
        intent.putExtra(EXTRA_OPEN_ROUTE, "suggestion/${item.id}")
    } else {
        intent.putExtra(EXTRA_OPEN_ROUTE, ROUTE_LISTS).putExtra(EXTRA_OPEN_LIST, item?.list ?: LIST_PACKAGES)
    }
    context.startActivity(intent)
}

// A thing's key: packages and follow-ups number their ids apart, so the list goes with the id
private fun keyOf(item: OpenItem): String {
    return "${item.list}:${item.id}"
}

// How many things are left, in words
private fun leftText(count: Int): String {
    // None, one, or more
    return when (count) {
        0 -> "Nothing on your lists"
        1 -> "1 thing on your lists"
        else -> "$count things on your lists"
    }
}

// The card: it grows from the widget (down, or up when the widget sits low), shows every list and folds back on a tap
// outside, Back or Done; ticks wait for Undo, and any still waiting are saved when the card closes
@Composable
private fun ListsCard(widget: Rect?, shrink: Float, onClose: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val light = rememberSceneLight()
    val sections by produceState<List<OpenSection>?>(null) { value = loadSections(context.applicationContext) }
    val ticked = remember { mutableStateMapOf<String, OpenItem>() }  // struck through, waiting for Undo
    val saved = remember { mutableStateMapOf<String, Boolean>() }  // saved, so off the card
    val waiting = remember { HashMap<String, kotlinx.coroutines.Job>() }
    val undone = remember { HashSet<String>() }
    var undo by remember { mutableStateOf<OpenItem?>(null) }
    val grow = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val quiet = remember { MutableInteractionSource() }

    // Fold back into the widget, then close
    val close: () -> Unit = {
        // Only once
        if (!closing) {
            closing = true
            scope.launch {
                grow.animateTo(0f, tween(GROW_MILLIS, easing = FastOutSlowInEasing))
                onClose()
            }
        }
    }

    // Tick a thing off (saved after the Undo time, or when the card closes), or untick it
    val tick: (OpenItem) -> Unit = { item ->
        val key = keyOf(item)

        // A second tap takes it back
        if (key in ticked) {
            undone.add(key)
            waiting.remove(key)?.cancel()
            ticked.remove(key)
            undo = if (undo == item) null else undo
        } else {
            undone.remove(key)
            ticked[key] = item
            undo = item
            waiting[key] = saving.launch {
                // Wait for Undo; save unless it was taken back, even if the card closes first
                try {
                    delay(UNDO_MILLIS)
                } finally {
                    // Not taken back: save it and take it off the card
                    if (key !in undone) {
                        withContext(NonCancellable) {
                            saveTick(context.applicationContext, item)
                            withContext(Dispatchers.Main) {
                                saved[key] = true
                                ticked.remove(key)
                                undo = if (undo == item) null else undo
                            }
                        }
                    }
                }
            }
        }
    }
    BackHandler { close() }
    LaunchedEffect(Unit) {
        grow.animateTo(1f, tween(GROW_MILLIS, easing = FastOutSlowInEasing))
    }
    DisposableEffect(Unit) {
        // Closing saves every tick still waiting for Undo
        onDispose {
            waiting.values.forEach { it.cancel() }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clickable(quiet, null) { close() }) {
        val screenHeight = maxHeight
        val margin = 12.dp
        val spot = widget?.let {
            cardSpot(it.left, it.top, it.width(), it.height(), shrink, constraints.maxWidth, with(density) { margin.toPx() })
        }
        val left = with(density) { spot?.left?.toDp() } ?: margin
        val top = with(density) { spot?.top?.toDp() } ?: 96.dp
        val width = with(density) { spot?.width?.toDp() } ?: (maxWidth - margin * 2)
        val closedHeight = with(density) { spot?.height?.toDp() } ?: 92.dp
        val shown = sections?.flatMap { it.items }?.filter { saved[keyOf(it)] != true }.orEmpty()
        val wanted = if (sections != null && shown.isEmpty()) 300.dp else screenHeight * OPEN_SHARE
        val bottomBar = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
        val below = screenHeight - top - bottomBar - 16.dp  // stops above the gesture bar
        val above = top + closedHeight - 48.dp
        val down = below >= wanted || below >= above  // grow up only when the widget sits low
        val openHeight = maxOf(closedHeight, minOf(wanted, if (down) below else above))
        val height = lerp(closedHeight, openHeight, grow.value)
        val cardTop = if (down) top else top + closedHeight - height
        Box(Modifier.offset(left, cardTop).size(width, height).clip(CARD_SHAPE)
            .border(1.dp, Color.White.copy(alpha = 0.18f), CARD_SHAPE).clickable(quiet, null) {}) {
            CardGlass(light, width, openHeight, down)
            Column(Modifier.fillMaxSize().alpha(grow.value)) {
                CardHeader(leftText(shown.size - ticked.size), close)
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    // Nothing left, or every list with what's left on it
                    if (sections != null && shown.isEmpty()) {
                        item { AllClear() }
                    }

                    // Each list that still has things on it
                    for (section in sections.orEmpty()) {
                        val left = section.items.filter { saved[keyOf(it)] != true }

                        // Only lists with things left
                        if (left.isNotEmpty()) {
                            item(key = section.list) { SectionHead(section, left.size - left.count { keyOf(it) in ticked }) }
                            items(left, key = { keyOf(it) }) { item ->
                                ItemRow(item, keyOf(item) in ticked, { tick(item) }) {
                                    openInDatebook(context, item)
                                    onClose()
                                }
                            }
                        }
                    }
                }
                GelButton(onClick = { openInDatebook(context, null); onClose() },
                    modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Open Lists in Datebook", fontWeight = FontWeight.Bold)
                }
            }
            val shownUndo = undo

            // The Undo bar for the last thing ticked off
            if (shownUndo != null) {
                UndoBar(tickedText(shownUndo), Modifier.align(Alignment.BottomCenter)) { tick(shownUndo) }
            }
        }
    }
}

// The card's glass: frosted dewdrops tinted by the light, painted at the open size and showing from the top (or the
// bottom, when it grows up) as the card grows
@Composable
private fun CardGlass(light: SceneLight, width: Dp, openHeight: Dp, down: Boolean) {
    val context = LocalContext.current
    val picture by produceState<android.graphics.Bitmap?>(null, light, width, openHeight) {
        value = withContext(Dispatchers.Default) {
            sceneBitmap(context, Scene.DEW, pictureLight(light), width.value, openHeight.value,
                SceneStyle(frosted = true, glass = glassColour(light, 0.8f)))
        }
    }
    val painted = picture

    // The picture once it's painted, plain glass before
    if (painted == null) {
        Box(Modifier.fillMaxSize().background(Color(glassColour(light, 0.92f))))
    } else {
        Image(painted.asImageBitmap(), null, Modifier.fillMaxWidth()
            .wrapContentHeight(if (down) Alignment.Top else Alignment.Bottom, unbounded = true).height(openHeight),
            contentScale = ContentScale.FillBounds)
    }
}

// The card's top: "Your lists", how many things are left, and Done
@Composable
private fun CardHeader(left: String, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Your lists", color = INK, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(left, color = MUTED, fontSize = 12.sp)
        }
        Box(Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape).clickable(onClick = onDone)
            .padding(horizontal = 14.dp, vertical = 7.dp)) {
            Text("Done", color = INK, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// A list's heading: its glass tile, its name and how many are left
@Composable
private fun SectionHead(section: OpenSection, left: Int) {
    val (icon, tint) = when (section.list) {
        LIST_PACKAGES -> Pair(DatebookIcons.Box, TILE_BLUE)
        LIST_BILLS -> Pair(DatebookIcons.Receipt, TILE_LEAF)
        else -> Pair(DatebookIcons.Book, TILE_AQUA)
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassTile(icon, null, size = 22.dp, tint = tint)
        Text(section.name.uppercase(), Modifier.weight(1f), color = HEAD, fontSize = 12.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
        Text("$left left", color = MUTED, fontSize = 11.sp)
    }
}

// One thing: the tick circle, its words (which open it) and its chip; struck through and faded once ticked
@Composable
private fun ItemRow(item: OpenItem, done: Boolean, onTick: () -> Unit, onOpen: () -> Unit) {
    val late = item.chip == "Late" || item.chip == "Overdue"
    Row(Modifier.fillMaxWidth().alpha(if (done) 0.45f else 1f)
        .drawBehind { drawLine(LINE, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
        .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val ring = if (done) Color.White.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.45f)
        val fill = if (done) Modifier.background(TICKED) else Modifier.background(Color.White.copy(alpha = 0.08f))
        Box(Modifier.size(26.dp).clip(CircleShape).then(fill).border(1.5.dp, ring, CircleShape)
            .clickable(onClick = onTick), contentAlignment = Alignment.Center) {
            // A check once it's ticked
            if (done) {
                Icon(DatebookIcons.Check, "Ticked off", Modifier.size(16.dp), tint = Color.White)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
            Text(item.main, color = INK, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None)
            Text(item.sub, color = if (late) LATE else MUTED, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(item.chip, Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (isUrgentChip(item.chip)) WARN_CHIP else BLUE_CHIP)
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp), color = Color.White, fontSize = 11.sp,
            fontWeight = FontWeight.Bold)
    }
}

// Every list is empty: a check on a glass tile
@Composable
private fun AllClear() {
    Column(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassTile(DatebookIcons.Check, null, size = 56.dp, tint = TILE_LEAF)
        Text("All clear", color = INK, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("No packages, bills or assignments right now.", color = MUTED, fontSize = 13.sp)
    }
}

// The bar under the card after a tick: what happened, and Undo
@Composable
private fun UndoBar(text: String, modifier: Modifier, onUndo: () -> Unit) {
    val quiet = remember { MutableInteractionSource() }
    Row(modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xEB081024))
        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
        .clickable(quiet, null) {}  // taps on the bar don't reach the button under it
        .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = INK, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.clip(CircleShape).clickable(onClick = onUndo).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text("Undo", color = HEAD, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
