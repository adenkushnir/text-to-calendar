// The Daily briefing widget opened up: soft teal-to-violet glass that grows from the 2 by 2 widget over the dimmed,
// blurred home screen, with Claude's line for the day, last night's sleep, John in his apartment for your energy
// (and the time of day outside), steps, the weather and any alert, and today's plans; it reads everything fresh each
// time it opens (and redraws the widget with it), and a tap outside folds it back
package io.github.adenkushnir.datebook.widgets
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import io.github.adenkushnir.datebook.MainActivity
import io.github.adenkushnir.datebook.briefing.ALERT_GLASS
import io.github.adenkushnir.datebook.briefing.ALERT_INK
import io.github.adenkushnir.datebook.briefing.Briefing
import io.github.adenkushnir.datebook.briefing.GLASS_BOTTOM
import io.github.adenkushnir.datebook.briefing.GLASS_MIDDLE
import io.github.adenkushnir.datebook.briefing.GLASS_TOP
import io.github.adenkushnir.datebook.briefing.SLEEP_RING
import io.github.adenkushnir.datebook.briefing.STEPS_RING
import io.github.adenkushnir.datebook.briefing.energyColour
import io.github.adenkushnir.datebook.briefing.johnPicture
import io.github.adenkushnir.datebook.briefing.johnSpot
import io.github.adenkushnir.datebook.briefing.loadBriefing
import io.github.adenkushnir.datebook.briefing.ringShare
import io.github.adenkushnir.datebook.health.HealthState
import io.github.adenkushnir.datebook.health.HealthToday
import io.github.adenkushnir.datebook.health.Mood
import io.github.adenkushnir.datebook.health.SAMSUNG_HEALTH_APP
import io.github.adenkushnir.datebook.health.SamsungHealth
import io.github.adenkushnir.datebook.health.asleepText
import io.github.adenkushnir.datebook.health.moodFor
import io.github.adenkushnir.datebook.health.sleepWord
import io.github.adenkushnir.datebook.scenery.SceneLight
import io.github.adenkushnir.datebook.scenery.rememberSceneLight
import io.github.adenkushnir.datebook.ui.DatebookIcons
import io.github.adenkushnir.datebook.ui.GelButton
import io.github.adenkushnir.datebook.ui.theme.DatebookTheme
import io.github.adenkushnir.datebook.weather.SKY_CLOUDY
import io.github.adenkushnir.datebook.weather.SKY_NIGHT
import io.github.adenkushnir.datebook.weather.SKY_RAIN
import io.github.adenkushnir.datebook.weather.SKY_SNOW
import java.text.NumberFormat
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
private const val BRIEFING_GROW_MILLIS = 380
private const val BRIEFING_BLUR_PX = 48
private const val OPEN_TALL = 0.86f  // the card opens to at most this share of the screen's height
private val BRIEFING_SHAPE = RoundedCornerShape(26.dp)
private val TILE_SHAPE = RoundedCornerShape(18.dp)
private val CHIP_SHAPE = RoundedCornerShape(14.dp)
private val INK = Color(0xFFFFFFFF)
private val SOFT = Color(0xDBFFFFFF)
private val TILE = Color(0x1FFFFFFF)
private val EDGE = Color(0x38FFFFFF)
private val GOOD_WORD = Color(0xFFC8F47E)
private val HEADER_TIME = DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a", Locale.US)
private val BED_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val GLASS = Brush.linearGradient(listOf(Color(GLASS_TOP), Color(GLASS_MIDDLE), Color(GLASS_BOTTOM)),
    Offset(0f, 0f), Offset(600f, 1400f))

// The opened briefing's window: see-through over the home screen, which it dims and blurs
class BriefingCardActivity : ComponentActivity() {
    // Dim and blur what's behind, then draw the card from the widget's spot
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.45f)

        // Blur the home screen too where Android can
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = BRIEFING_BLUR_PX }
        }
        val widget = intent.sourceBounds
        val shrink = intent.getFloatExtra(EXTRA_SHRINK, 1f)
        setContent {
            DatebookTheme {
                BriefingCard(widget, shrink, this) { finish() }
            }
        }
    }
}

// Open Samsung Health (its store page when it isn't installed)
private fun openSamsungHealth(context: Context) {
    val app = context.packageManager.getLaunchIntentForPackage(SAMSUNG_HEALTH_APP)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$SAMSUNG_HEALTH_APP"))
    context.startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// Open Datebook's home
private fun openDatebookHome(context: Context) {
    context.startActivity(Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
}

// The card: it grows from the widget out to the screen's width (staying where it fits), reads everything fresh and
// redraws the widget, and folds back on a tap outside, Back or Done
@Composable
private fun BriefingCard(widget: Rect?, shrink: Float, activity: Activity, onClose: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val light = rememberSceneLight()
    var briefing by remember { mutableStateOf<Briefing?>(null) }
    var reads by remember { mutableIntStateOf(0) }  // goes up to read everything again, like after connecting
    val grow = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val quiet = remember { MutableInteractionSource() }

    // Fold back into the widget, then close
    val close: () -> Unit = {
        // Only once
        if (!closing) {
            closing = true
            scope.launch {
                grow.animateTo(0f, tween(BRIEFING_GROW_MILLIS, easing = FastOutSlowInEasing))
                onClose()
            }
        }
    }

    // Ask Samsung Health for permission, then read again
    val connect: () -> Unit = {
        scope.launch {
            // Read again once it's allowed
            if (SamsungHealth.connect(activity)) {
                reads++
            }
        }
    }
    BackHandler { close() }
    LaunchedEffect(Unit) {
        grow.animateTo(1f, tween(BRIEFING_GROW_MILLIS, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(reads) {
        briefing = loadBriefing(context.applicationContext)
        refreshBriefingWidget(context.applicationContext)
    }
    BoxWithConstraints(Modifier.fillMaxSize().clickable(quiet, null) { close() }) {
        val margin = 12.dp
        val screenHeight = maxHeight
        val spot = widget?.let {
            cardSpot(it.left, it.top, it.width(), it.height(), shrink, constraints.maxWidth,
                with(density) { margin.toPx() })
        }
        val closedLeft = with(density) { spot?.left?.toDp() } ?: (maxWidth / 2 - 85.dp)
        val closedTop = with(density) { spot?.top?.toDp() } ?: 120.dp
        val closedWidth = with(density) { spot?.width?.toDp() } ?: 170.dp
        val closedHeight = with(density) { spot?.height?.toDp() } ?: 170.dp
        val topBar = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
        val bottomBar = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
        val openWidth = maxWidth - margin * 2
        val openHeight = minOf(screenHeight * OPEN_TALL, screenHeight - topBar - bottomBar - 28.dp)
        val lowest = screenHeight - bottomBar - 16.dp - openHeight  // the highest the top can be and still fit
        val openTop = closedTop.coerceIn(topBar + 12.dp, maxOf(topBar + 12.dp, lowest))
        val left = lerp(closedLeft, margin, grow.value)
        val top = lerp(closedTop, openTop, grow.value)
        val width = lerp(closedWidth, openWidth, grow.value)
        val height = lerp(closedHeight, openHeight, grow.value)
        Box(Modifier.offset(left, top).size(width, height).clip(BRIEFING_SHAPE).background(GLASS)
            .border(1.dp, EDGE, BRIEFING_SHAPE).clickable(quiet, null) {}) {
            Box(Modifier.fillMaxWidth().height(140.dp)
                .background(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x00FFFFFF)))))
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).size(openWidth, openHeight)
                .alpha(grow.value)) {
                CardInside(briefing, light, close, connect)
            }
        }
    }
}

// Everything inside the card, laid out at its open size and scrolling when it's taller
@Composable
private fun CardInside(briefing: Briefing?, light: SceneLight, onDone: () -> Unit, onConnect: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp,
        top = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(onDone)

        // Nothing read yet: a quiet line until it comes in
        if (briefing == null) {
            Text("Reading your morning…", color = SOFT, fontSize = 14.sp)
        } else {
            HealthNote(briefing.health.state, onConnect)
            Text(briefing.summary, color = INK, fontSize = 15.sp, lineHeight = 21.sp)
            SleepTile(briefing.health) { openSamsungHealth(context) }
            JohnTile(briefing.health, light) { openSamsungHealth(context) }
            DayTile(briefing)
            GelButton(onClick = { openDatebookHome(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("Open Datebook", fontWeight = FontWeight.Bold)
            }
            Text(footer(briefing), Modifier.fillMaxWidth(), color = SOFT, fontSize = 11.sp,
                textAlign = TextAlign.Center)
        }
    }
}

// Where the card's words came from
private fun footer(briefing: Briefing): String {
    val summary = if (briefing.byClaude) "Summary by Claude" else "Datebook's own summary (Claude couldn't be reached)"
    return if (briefing.health.state == HealthState.CONNECTED) "$summary · scores from Samsung Health" else summary
}

// The card's top: "Daily briefing", today and the time, and Done
@Composable
private fun Header(onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Daily briefing", color = INK, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(ZonedDateTime.now().format(HEADER_TIME), color = SOFT, fontSize = 12.sp)
        }
        Box(Modifier.clip(CircleShape).background(Color(0x33FFFFFF)).border(1.dp, EDGE, CircleShape)
            .clickable(onClick = onDone).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Done", color = INK, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// What to do when Samsung Health can't be read: connect it, install or update it, or (on a build without the SDK)
// just say so; nothing when it's connected
@Composable
private fun HealthNote(state: HealthState, onConnect: () -> Unit) {
    // Each state's words, and whether a tap can fix it
    val (title, words) = when (state) {
        HealthState.CONNECTED -> return
        HealthState.NOT_ALLOWED -> Pair("Connect Samsung Health", "To show your sleep, energy and steps")
        HealthState.MISSING -> Pair("Samsung Health needs updating", "Tap to install or update it")
        HealthState.NO_SDK -> Pair("No Samsung Health in this build", "Add Samsung's SDK file to app/libs")
    }
    val tap = if (state == HealthState.NO_SDK) Modifier else Modifier.clickable(onClick = onConnect)
    Row(Modifier.fillMaxWidth().clip(TILE_SHAPE).background(Color(0x29FFFFFF)).border(1.dp, EDGE, TILE_SHAPE)
        .then(tap).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(DatebookIcons.Bolt, null, Modifier.size(22.dp), tint = INK)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = INK, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(words, color = SOFT, fontSize = 12.sp)
        }
    }
}

// A ring drawn the briefing way: a faint track and the filled part from the top, with round ends
@Composable
private fun Ring(share: Float, colour: Color, size: Dp, stroke: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val width = stroke.toPx()
        val inset = width / 2
        val box = Size(this.size.width - width, this.size.height - width)
        drawArc(Color(0x33FFFFFF), 0f, 360f, false, Offset(inset, inset), box, style = Stroke(width))

        // An empty ring is just its track
        if (share > 0f) {
            drawArc(colour, -90f, 360f * share, false, Offset(inset, inset), box,
                style = Stroke(width, cap = StrokeCap.Round))
        }
    }
}

// Last night's sleep: its ring with the score and a word, then bedtime, wake-up and time asleep
@Composable
private fun SleepTile(health: HealthToday, onTap: () -> Unit) {
    val sleep = health.sleep
    Row(Modifier.fillMaxWidth().clip(TILE_SHAPE).background(TILE).clickable(onClick = onTap).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(contentAlignment = Alignment.Center) {
            Ring(ringShare(sleep?.score, 100), Color(SLEEP_RING), 96.dp, 8.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(sleep?.score?.toString() ?: "–", color = INK, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(sleepWord(sleep?.score), color = if (sleep?.score != null) GOOD_WORD else SOFT, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Sleep", color = INK, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            SleepLine(DatebookIcons.Moon, "Bed ${clock(sleep?.bedtime)}")
            SleepLine(DatebookIcons.Sun, "Up ${clock(sleep?.wake)}")
            SleepLine(DatebookIcons.Clock, asleepText(sleep?.asleep))
        }
    }
}

// A time like "11:27 PM", or a dash when it isn't in
private fun clock(time: LocalTime?): String {
    return time?.format(BED_TIME) ?: "–"
}

// One line of the sleep tile, with its icon
@Composable
private fun SleepLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = INK)
        Spacer(Modifier.width(8.dp))
        Text(text, color = INK, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

// John in his apartment for today's energy, in the light outside now (fading to the next light as the day moves),
// cropped around him, with the energy score and steps on glass chips under the picture
@Composable
private fun JohnTile(health: HealthToday, light: SceneLight, onTap: () -> Unit) {
    val mood = moodFor(health.energy)
    Column(Modifier.fillMaxWidth().clip(TILE_SHAPE).background(TILE).clickable(onClick = onTap)) {
        Box(Modifier.fillMaxWidth().height(160.dp)) {
            JohnPicture(mood, light)
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(Modifier.weight(1f)) {
                Text(health.energy?.toString() ?: "–", color = INK, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text("Energy · ${mood.word}", color = Color(energyColour(mood)), fontSize = 12.sp,
                    fontWeight = FontWeight.Bold)
            }
            Chip(Modifier.weight(1f)) {
                Ring(ringShare(health.steps, health.stepsGoal), Color(STEPS_RING), 22.dp, 4.dp)
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(health.steps?.let { thousands(it) } ?: "–", color = INK, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold)
                    Text("of ${thousands(health.stepsGoal)} steps", color = SOFT, fontSize = 10.sp)
                }
            }
        }
    }
}

// John's picture for a mood, cropped around him (closer in when he's on the sofa or in bed), with the next light
// fading in on top during a change
@Composable
private fun JohnPicture(mood: Mood, light: SceneLight) {
    val spot = johnSpot(mood)
    val place = BiasAlignment(spot.across * 2 - 1, spot.down * 2 - 1)
    val origin = TransformOrigin(spot.across, spot.down)

    // How far to zoom in on him
    val zoom = when (mood) {
        Mood.LOW -> 1.25f
        Mood.NONE -> 1.8f
        else -> 1f
    }
    val framed = Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
        .graphicsLayer { scaleX = zoom; scaleY = zoom; transformOrigin = origin }
    Image(painterResource(johnPicture(mood, light.from)), null, framed, place, ContentScale.Crop)

    // During a fade, the next light shows through on top
    if (light.mix > 0f) {
        Image(painterResource(johnPicture(mood, light.to)), null, framed.alpha(light.mix), place, ContentScale.Crop)
    }
}

// A number with thousands commas, like "10,000"
private fun thousands(number: Number): String {
    return NumberFormat.getIntegerInstance(Locale.US).format(number)
}

// A glass chip under John's picture
@Composable
private fun Chip(modifier: Modifier, content: @Composable () -> Unit) {
    Row(modifier.clip(CHIP_SHAPE).background(Color(0x1FFFFFFF)).border(1.dp, EDGE, CHIP_SHAPE)
        .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        content()
    }
}

// The weather's icon for its look now
private fun skyIcon(sky: String?): ImageVector {
    // Pick the icon for the sky
    return when (sky) {
        SKY_RAIN -> DatebookIcons.Rain
        SKY_SNOW -> DatebookIcons.Snow
        SKY_CLOUDY -> DatebookIcons.Cloud
        SKY_NIGHT -> DatebookIcons.Moon
        else -> DatebookIcons.Sun
    }
}

// The day: the weather now and today, any severe weather alert, and today's plans
@Composable
private fun DayTile(briefing: Briefing) {
    Column(Modifier.fillMaxWidth().clip(TILE_SHAPE).background(TILE)) {
        // The weather, when there's a forecast
        if (briefing.weather != null || briefing.temp != null) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(skyIcon(briefing.sky), null, Modifier.size(20.dp), tint = INK)
                Spacer(Modifier.width(8.dp))
                Text(briefing.temp?.let { "$it°" } ?: "", color = INK, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(briefing.weather.orEmpty(), color = SOFT, fontSize = 13.sp)
            }
        }

        // A severe weather alert, in amber
        if (briefing.alert != null) {
            Row(Modifier.fillMaxWidth().background(Color(ALERT_GLASS)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(DatebookIcons.Warn, null, Modifier.size(20.dp), tint = Color(ALERT_INK))
                Spacer(Modifier.width(8.dp))
                Text(briefing.alert, color = Color(ALERT_INK), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Today's plans, or a free day
        if (briefing.plans.isEmpty()) {
            PlanRow(null, "Nothing planned today")
        }

        // Each plan on its own row
        for (plan in briefing.plans) {
            PlanRow(plan.time, plan.title)
        }
    }
}

// One plan: its time, then its title (just the words for a free day)
@Composable
private fun PlanRow(time: String?, title: String) {
    Row(Modifier.fillMaxWidth().border(0.5.dp, Color(0x22FFFFFF)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // The time, when there is one
        if (time != null) {
            Text(time, Modifier.width(70.dp), color = INK, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Text(title, color = if (time == null) SOFT else INK, fontSize = 14.sp, maxLines = 1)
    }
}
