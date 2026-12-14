// The widgets' pictures, painted as bitmaps since home-screen widgets can't blur or blend: each widget's scene for
// the light outside (sharp, frosted, or greyed and tinted by the lights' colour) with the glass edge and rounded
// corners, the lights' glowing power buttons, and the tap-to-set bars
package io.github.adenkushnir.datebook.widgets
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import io.github.adenkushnir.datebook.scenery.Light
import io.github.adenkushnir.datebook.scenery.Scene
import io.github.adenkushnir.datebook.scenery.SceneLight
import io.github.adenkushnir.datebook.scenery.SunPlace
import io.github.adenkushnir.datebook.scenery.lightAt
import io.github.adenkushnir.datebook.scenery.pictureFor
import io.github.adenkushnir.datebook.scenery.sunTimes
import io.github.adenkushnir.datebook.places.TravelSettings
import io.github.adenkushnir.datebook.ui.glassTint
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
private const val MAX_SIDE_PX = 900f  // keeps each widget's pictures small enough to send to the home screen
private const val CORNER_DP = 26f
private const val WHITE = 0xFFFFFFFF.toInt()

// How a widget's scene is painted: frosted or sharp, greyed, tinted by a lamp colour (null for none), the glass tint
// over it (ARGB, alpha included), and where the picture is cropped from top to bottom (0 to 1)
data class SceneStyle(val frosted: Boolean, val grey: Boolean = false, val lamp: Int? = null, val glass: Int = 0,
    val focusY: Float = 0.5f)

// The light outside now, from today's sun times where the phone is (the same light as the app's scenes)
suspend fun lightNow(context: Context): SceneLight {
    val zone = ZoneId.systemDefault()
    val place = withContext(Dispatchers.IO) { SunPlace(context).find(TravelSettings(context).home(), zone) }
    val now = ZonedDateTime.now(zone)
    return lightAt(now.hour * 60.0 + now.minute, sunTimes(LocalDate.now(zone), place.first, place.second, zone))
}

// The one picture to show for a light: the one its fade is closer to
fun pictureLight(light: SceneLight): Light {
    return if (light.mix < 0.5f) light.from else light.to
}

// The light's glass tint as ARGB at an opacity (0 to 1)
fun glassColour(light: SceneLight, alpha: Float): Int {
    val tint = glassTint(light).toArgb()
    return ((alpha * 255).roundToInt() shl 24) or (tint and 0xFFFFFF)
}

// How many pixels to paint per dp: the screen's density, lowered so the longest side stays under the cap
private fun pixelsPerDp(context: Context, widthDp: Float, heightDp: Float): Float {
    return min(context.resources.displayMetrics.density, MAX_SIDE_PX / max(widthDp, heightDp).coerceAtLeast(1f))
}

// A widget's whole background: its scene for the light, cropped to the widget, styled, with a soft gloss across the
// top, a faint light edge and rounded corners
fun sceneBitmap(context: Context, scene: Scene, light: Light, widthDp: Float, heightDp: Float,
    style: SceneStyle): Bitmap {
    val scale = pixelsPerDp(context, widthDp, heightDp)
    val width = (widthDp * scale).roundToInt().coerceAtLeast(1)
    val height = (heightDp * scale).roundToInt().coerceAtLeast(1)
    val options = BitmapFactory.Options().apply { inSampleSize = if (style.frosted) 4 else 1 }
    val picture = BitmapFactory.decodeResource(context.resources, pictureFor(scene, light), options)
    val inside = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(inside)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    // Greyed pictures lose their colour and dim, so a lamp colour can tint them
    if (style.grey) {
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        matrix.postConcat(ColorMatrix().apply { setScale(0.6f, 0.6f, 0.6f, 1f) })
        paint.colorFilter = ColorMatrixColorFilter(matrix)
    }

    // Frosted pictures are blurred by shrinking them a lot and stretching them back
    if (style.frosted) {
        val small = Bitmap.createBitmap((width / 14).coerceAtLeast(2), (height / 14).coerceAtLeast(2),
            Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(picture, cropFor(picture, width, height, style.focusY),
            Rect(0, 0, small.width, small.height), paint)
        canvas.drawBitmap(small, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
    } else {
        canvas.drawBitmap(picture, cropFor(picture, width, height, style.focusY), Rect(0, 0, width, height), paint)
    }

    // The lamp colour takes over the greyed picture's colour, keeping its light and shade
    if (style.lamp != null) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply {
            color = style.lamp
            blendMode = BlendMode.COLOR
        })
    }
    canvas.drawColor(style.glass)
    canvas.drawRect(0f, 0f, width.toFloat(), height * 0.35f, Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, height * 0.35f, withAlpha(WHITE, 0.12f), 0, Shader.TileMode.CLAMP)
    })
    return rounded(inside, CORNER_DP * scale, scale)
}

// The part of a picture that fills a widget's shape, cut from the middle across and at focusY down
private fun cropFor(picture: Bitmap, width: Int, height: Int, focusY: Float): Rect {
    val aspect = width / height.toFloat()
    val cropWidth = min(picture.width.toFloat(), picture.height * aspect)
    val cropHeight = cropWidth / aspect
    val left = (picture.width - cropWidth) / 2
    val top = ((picture.height - cropHeight) * focusY).coerceIn(0f, picture.height - cropHeight)
    return Rect(left.roundToInt(), top.roundToInt(), (left + cropWidth).roundToInt(), (top + cropHeight).roundToInt())
}

// A picture with rounded corners and a faint light edge
private fun rounded(picture: Bitmap, radius: Float, scale: Float): Bitmap {
    val result = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val box = RectF(0f, 0f, picture.width.toFloat(), picture.height.toFloat())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(picture, Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP) }
    canvas.drawRoundRect(box, radius, radius, paint)
    val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = scale
        color = withAlpha(WHITE, 0.2f)
    }
    box.inset(scale / 2, scale / 2)
    canvas.drawRoundRect(box, radius, radius, edge)
    return result
}

// A colour at an opacity (0 to 1)
fun withAlpha(colour: Int, alpha: Float): Int {
    return ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or (colour and 0xFFFFFF)
}

// A power button: lit, it glows in the lamp's colour; off (lamp null), it's clear glass; the bitmap has room around
// the button for the glow
fun orbBitmap(context: Context, sizeDp: Float, glowDp: Float, lamp: Int?): Bitmap {
    val scale = context.resources.displayMetrics.density.coerceAtMost(3f)
    val side = ((sizeDp + glowDp * 2) * scale).roundToInt()
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val centre = side / 2f
    val radius = sizeDp * scale / 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Lit: a glow and a bright centre fading to the lamp's colour; off: faint glass with an edge
    if (lamp != null) {
        paint.color = lamp
        paint.setShadowLayer(glowDp * scale, 0f, 0f, lamp)
        canvas.drawCircle(centre, centre, radius, paint)
        paint.clearShadowLayer()
        paint.shader = RadialGradient(centre, centre - radius * 0.3f, radius * 1.1f, intArrayOf(WHITE, lamp, lamp),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(centre, centre, radius, paint)
    } else {
        paint.color = withAlpha(WHITE, 0.1f)
        canvas.drawCircle(centre, centre, radius, paint)
    }
    paint.shader = null
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = scale
    paint.color = withAlpha(WHITE, 0.4f)
    canvas.drawCircle(centre, centre, radius - scale / 2, paint)
    drawPower(canvas, centre, radius * 0.42f, scale * 2.4f)
    return bitmap
}

// The power symbol: an open ring with a line through its gap
private fun drawPower(canvas: Canvas, centre: Float, size: Float, stroke: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
        color = WHITE
        setShadowLayer(stroke, 0f, 0f, withAlpha(0, 0.35f))
    }
    canvas.drawArc(RectF(centre - size, centre - size * 0.8f, centre + size, centre + size * 1.2f), -60f, 300f, false,
        paint)
    canvas.drawLine(centre, centre - size * 1.05f, centre, centre - size * 0.05f, paint)
}

// A tap-to-set bar: a rounded track painted with colours left to right (at their stops, or evenly), faint marks at
// each tenth when asked, and the glass knob at a share of the way along (0 to 1)
fun barBitmap(context: Context, widthDp: Float, heightDp: Float, colours: IntArray, stops: FloatArray?,
    share: Float, marks: Boolean): Bitmap {
    val scale = pixelsPerDp(context, widthDp, heightDp)
    val width = (widthDp * scale).roundToInt().coerceAtLeast(2)
    val height = (heightDp * scale).roundToInt().coerceAtLeast(2)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val radius = height / 2f
    val track = RectF(0f, 0f, width.toFloat(), height.toFloat())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, width.toFloat(), 0f, colours, stops, Shader.TileMode.CLAMP)
    }
    canvas.drawRoundRect(track, radius, radius, paint)

    // A faint mark at each tenth shows where taps land
    if (marks) {
        val mark = Paint().apply { color = withAlpha(WHITE, 0.14f) }

        // Each tenth inside the track
        for (tenth in 1..9) {
            val x = width * tenth / 10f
            canvas.drawRect(x - scale / 2, height * 0.2f, x + scale / 2, height * 0.8f, mark)
        }
    }
    val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = scale
        color = withAlpha(WHITE, 0.25f)
    }
    track.inset(scale / 2, scale / 2)
    canvas.drawRoundRect(track, radius, radius, edge)
    val knob = height / 2f - 4 * scale
    val x = knob + 4 * scale + (width - 2 * (knob + 4 * scale)) * share.coerceIn(0f, 1f)
    val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(x, height / 2f - knob * 0.4f, knob * 1.4f, WHITE, 0xFFCFEAFA.toInt(),
            Shader.TileMode.CLAMP)
        setShadowLayer(3 * scale, 0f, scale, withAlpha(0, 0.45f))
    }
    canvas.drawCircle(x, height / 2f, knob, knobPaint)
    return bitmap
}

// A colour as a grey of the same lightness
fun greyOf(colour: Int): Int {
    val grey = ((colour shr 16 and 0xFF) * 0.3f + (colour shr 8 and 0xFF) * 0.59f + (colour and 0xFF) * 0.11f)
        .roundToInt()
    return argb(grey, grey, grey)
}

// The colour bar's paint: warm white to daylight, then every hue around the wheel
fun colourBarPaint(): Pair<IntArray, FloatArray> {
    val hues = (0..6).map { it * 60f }
    val colours = intArrayOf(colourAt(0), colourAt(WHITES_END)) + hues.map { hueColour(it % 360f) }.toIntArray()
    val stops = floatArrayOf(0f, WHITES_END / 100f) + hues.map { (WHITES_END + (100 - WHITES_END) * it / 360f) / 100f }
        .toFloatArray()
    return Pair(colours, stops)
}
