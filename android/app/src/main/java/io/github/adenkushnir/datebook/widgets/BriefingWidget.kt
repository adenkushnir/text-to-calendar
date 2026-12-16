// The Daily briefing widget (2 by 2): soft teal-to-violet glass with last night's sleep score as the big ring on the
// left, and today's energy score (coloured for John's mood) and steps as two small rings beside it; it shows the
// numbers from the last time the card was opened, and a tap opens the card over the home screen
package io.github.adenkushnir.datebook.widgets
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import io.github.adenkushnir.datebook.R
import io.github.adenkushnir.datebook.briefing.BriefingStore
import io.github.adenkushnir.datebook.briefing.GLASS_BOTTOM
import io.github.adenkushnir.datebook.briefing.GLASS_MIDDLE
import io.github.adenkushnir.datebook.briefing.GLASS_TOP
import io.github.adenkushnir.datebook.briefing.SLEEP_RING
import io.github.adenkushnir.datebook.briefing.STEPS_RING
import io.github.adenkushnir.datebook.briefing.energyColour
import io.github.adenkushnir.datebook.briefing.ringShare
import io.github.adenkushnir.datebook.health.HealthToday
import io.github.adenkushnir.datebook.health.moodFor
import kotlin.math.min
private const val BRIEFING_TAP_REQUEST = 8  // keeps this tap spot's PendingIntent apart from the Lists one
private const val FACE_CORNER_DP = 26f
private const val FACE_MAX_PX = 900f
private const val WHITE = 0xFFFFFFFF.toInt()
private const val TRACK = 0x33FFFFFF

// The intent that opens the briefing card, with how much the home screen shrinks the widget (1 when it doesn't)
fun briefingCardIntent(context: Context, shrink: Float = 1f): Intent {
    return Intent(context, BriefingCardActivity::class.java).setData(Uri.parse("datebook://briefing-card"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(EXTRA_SHRINK, shrink)
}

// The Daily briefing widget
class BriefingWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact  // paint the rings at the widget's real size

    // Draw the last numbers, loading them again whenever the card has read new ones
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = BriefingStore(context).last()
        val start = refreshesOf(context, id)
        provideContent {
            val refreshes = currentState(REFRESHES) ?: 0
            val face by produceState(first, refreshes) {
                // The first numbers are already loaded; load again after each refresh
                if (refreshes != start) {
                    value = BriefingStore(context).last()
                }
            }
            BriefingContent(face)
        }
    }
}

// Lets Android place the Daily briefing widget
class BriefingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BriefingWidget()
}

// Redraw the briefing widget with the numbers just read
suspend fun refreshBriefingWidget(context: Context) {
    refresh(context, BriefingWidget())
}

// The widget: the painted face, and a see-through spot on top that opens the card from where the widget sits
@Composable
private fun BriefingContent(face: HealthToday) {
    val context = LocalContext.current
    val size = LocalSize.current
    val pictures = rememberPictures(size, face) {
        mapOf("face" to briefingFace(context, size.width.value, size.height.value, face))
    }
    val picture = pictures["face"]
    Box(GlanceModifier.fillMaxSize()) {
        // The face once it's painted (Glance shows nothing for a moment before)
        if (picture != null) {
            Image(ImageProvider(picture), faceWords(face), GlanceModifier.fillMaxSize(), ContentScale.FillBounds)
        }
        BriefingTapSpot(context)
    }
}

// The face in words, for screen readers
private fun faceWords(face: HealthToday): String {
    val sleep = face.sleep?.score?.let { "Sleep $it" } ?: "Sleep not in"
    val energy = face.energy?.let { "energy $it" } ?: "energy not in"
    val steps = face.steps?.let { "$it steps" } ?: "steps not in"
    return "Daily briefing: $sleep, $energy, $steps. Tap to open."
}

// A see-through spot over the whole widget that opens the card; made apart from Glance, whose taps can't be changed,
// so Android adds where the widget sits and the card grows from there
@Composable
private fun BriefingTapSpot(context: Context) {
    val shrink = (LocalAppWidgetOptions.current.get(SAMSUNG_SHRINK) as? Number)?.toFloat() ?: 1f  // One UI only
    val tap = PendingIntent.getActivity(context, BRIEFING_TAP_REQUEST, briefingCardIntent(context, shrink),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    val views = RemoteViews(context.packageName, R.layout.w_tap_spot)
    views.setOnClickPendingIntent(R.id.w_tap_spot, tap)
    AndroidRemoteViews(views, GlanceModifier.fillMaxSize())
}

// Paint the whole face: the glass, its gloss and edge, the big sleep ring with its moon and score, and the small
// energy and steps rings (a dash for a number that isn't in)
fun briefingFace(context: Context, widthDp: Float, heightDp: Float, face: HealthToday): Bitmap {
    val scale = min(context.resources.displayMetrics.density, FACE_MAX_PX / maxOf(widthDp, heightDp, 1f))
    val width = (widthDp * scale).toInt().coerceAtLeast(1)
    val height = (heightDp * scale).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val corner = FACE_CORNER_DP * scale
    val shape = Path()
    shape.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), corner, corner, Path.Direction.CW)
    canvas.clipPath(shape)
    canvas.drawPaint(Paint().apply {
        shader = LinearGradient(0f, 0f, width * 0.55f, height.toFloat(),
            intArrayOf(GLASS_TOP, GLASS_MIDDLE, GLASS_BOTTOM), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    })
    canvas.drawRect(0f, 0f, width.toFloat(), height * 0.35f, Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, height * 0.35f, 0x33FFFFFF, 0, Shader.TileMode.CLAMP)
    })
    canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * scale
        color = 0x38FFFFFF
    })
    val unit = min(width, height) / 160f  // the design's widget is 160 wide
    val left = (width - 132 * unit) / 2  // the rings fill 132 of it, centred
    val middleY = height / 2f
    val bigX = left + 40 * unit
    drawRing(canvas, bigX, middleY, 33.3f * unit, 8 * unit, SLEEP_RING, ringShare(face.sleep?.score, 100))
    val number = bold(24 * unit)
    val digits = textSize(number)
    val moonSize = 11 * unit
    val numberTop = middleY - (digits - moonSize - 3 * unit) / 2  // moon and number together sit in the middle
    drawMoon(canvas, bigX, numberTop - 3 * unit - moonSize / 2, moonSize)
    canvas.drawText(face.sleep?.score?.toString() ?: "–", bigX, numberTop + digits, number)
    val smallX = left + 109 * unit
    val energyY = middleY - 27 * unit
    val stepsY = middleY + 27 * unit
    val smallRadius = 19.2f * unit
    drawRing(canvas, smallX, energyY, smallRadius, 5.4f * unit, energyColour(moodFor(face.energy)),
        ringShare(face.energy, 100))
    val energy = bold(15 * unit)
    canvas.drawText(face.energy?.toString() ?: "–", smallX, energyY + textSize(energy) / 2, energy)
    drawRing(canvas, smallX, stepsY, smallRadius, 5.4f * unit, STEPS_RING, ringShare(face.steps, face.stepsGoal))
    drawFootprints(canvas, smallX, stepsY, 16 * unit)
    return bitmap
}

// White bold text of a size, centred on where it's drawn
private fun bold(size: Float): Paint {
    return Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE
        textSize = size
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
}

// Two footprints in the steps ring's colour, centred on a spot, drawn in the design icon's 24-wide box
private fun drawFootprints(canvas: Canvas, centreX: Float, centreY: Float, size: Float) {
    val unit = size / 24
    val left = centreX - size / 2
    val top = centreY - size / 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * unit
        color = STEPS_RING
    }
    canvas.drawOval(RectF(left + 5 * unit, top + 4 * unit, left + 11 * unit, top + 14 * unit), paint)
    canvas.drawOval(RectF(left + 13 * unit, top + 9 * unit, left + 19 * unit, top + 19 * unit), paint)
}

// How tall the number's digits are
private fun textSize(paint: Paint): Float {
    return paint.textSize * 0.72f
}

// One ring: its faint track all the way round, then the filled part from the top, clockwise, with round ends
private fun drawRing(canvas: Canvas, centreX: Float, centreY: Float, radius: Float, stroke: Float, colour: Int,
    share: Float) {
    val box = RectF(centreX - radius, centreY - radius, centreX + radius, centreY + radius)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
        color = TRACK
    }
    canvas.drawOval(box, paint)

    // An empty ring is just its track
    if (share > 0f) {
        paint.color = colour
        canvas.drawArc(box, -90f, 360f * share, false, paint)
    }
}

// A small crescent moon in the sleep ring's colour, centred on a spot
private fun drawMoon(canvas: Canvas, centreX: Float, centreY: Float, size: Float) {
    val radius = size / 2
    val moon = Path().apply { addCircle(centreX, centreY, radius, Path.Direction.CW) }
    val bite = Path()
    bite.addCircle(centreX + radius * 0.55f, centreY - radius * 0.35f, radius * 0.85f, Path.Direction.CW)
    moon.op(bite, Path.Op.DIFFERENCE)
    canvas.drawPath(moon, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SLEEP_RING })
}
