// The mood designer's preview: the wall strip drawn as 15 glowing segments round a frame (1 at the bottom left,
// running round clockwise, as on the real wall) with the living room's two lamps under it, all moving roughly as the
// mood's effect or wall animation does; plus the wall animation's pattern tiles and their JSON for Nestor
package io.github.adenkushnir.datebook.moods
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
const val SEGMENTS = 15  // the wall strip's segments
const val CUSTOM_PATTERN = "custom"  // an animation the tiles can't show (layers, frames), kept as it is
private val JSON = jacksonObjectMapper()

// One pattern tile: Nestor's name for the pattern, its label, and the motions it can have (the first is used at first)
class PatternTile(val id: String, val label: String, val motions: List<String>)

// The wall animation's pattern tiles, "" being no animation
val PATTERN_TILES = listOf(
    PatternTile("", "None", emptyList()),
    PatternTile("band", "Band", listOf("bounce", "forward", "back")),
    PatternTile("gradient", "Gradient", listOf("forward", "back", "none")),
    PatternTile("blocks", "Blocks", listOf("forward", "back", "swap", "none")),
    PatternTile("wave", "Wave", listOf("forward", "back")),
    PatternTile("comet", "Comet", listOf("forward", "back")),
    PatternTile("fill", "Fill", listOf("fill-empty", "fill", "empty")),
    PatternTile("sparkle", "Sparkle", emptyList()),
    PatternTile("ripple", "Ripple", emptyList()),
)

// The pattern and motion in an animation's JSON ("" and "" for none); one the tiles can't show is CUSTOM_PATTERN
fun patternOf(animation: String): Pair<String, String> {
    // No animation, or one that isn't JSON
    if (animation.isBlank()) {
        return Pair("", "")
    }
    val node = runCatching { JSON.readTree(animation) }.getOrNull() ?: return Pair(CUSTOM_PATTERN, "")
    val pattern = node.path("pattern").asText("")
    val known = PATTERN_TILES.firstOrNull { it.id == pattern && pattern.isNotBlank() }
    return if (known == null) Pair(CUSTOM_PATTERN, "") else Pair(pattern, node.path("motion").asText(""))
}

// The JSON for a pattern tile and its motion ("" for no animation)
fun animationOf(pattern: String, motion: String): String {
    val tile = PATTERN_TILES.firstOrNull { it.id == pattern && pattern.isNotBlank() } ?: return ""
    val fields = mutableMapOf<String, Any>("pattern" to pattern)

    // Only patterns with motions take one
    if (tile.motions.isNotEmpty()) {
        fields["motion"] = motion.takeIf { it in tile.motions } ?: tile.motions.first()
    }
    return JSON.writeValueAsString(fields)
}

// The colour (0xRRGGBB) a mood's colours blend to at a spot from 0 to 1 round the list (wrapping back to the first)
private fun blend(colours: List<Int>, spot: Float): Int {
    // One colour has nothing to blend with
    if (colours.size < 2) {
        return colours.firstOrNull() ?: 0xFFA657
    }
    val place = ((spot % 1f + 1f) % 1f) * colours.size
    val first = colours[place.toInt() % colours.size]
    val second = colours[(place.toInt() + 1) % colours.size]
    return mix(first, second, place - place.toInt())
}

// Two colours mixed: share 0 is the first, 1 the second
private fun mix(first: Int, second: Int, share: Float): Int {
    val parts = listOf(16, 8, 0).map { shift ->
        val start = first shr shift and 0xFF
        val end = second shr shift and 0xFF
        (start + (end - start) * share).toInt().coerceIn(0, 255) shl shift
    }
    return parts.sum()
}

// A colour dimmed to a share of itself (0 dark, 1 full)
private fun dim(colour: Int, share: Float): Int {
    return mix(0x000000, colour, share.coerceIn(0f, 1f))
}

// What each segment shows at a moment (seconds), from the wall animation's pattern, else the mood's effect
fun stripFrame(mood: SavedMood, seconds: Float): List<Int> {
    val colours = mood.colours.map { colourValue(it) }.ifEmpty { listOf(0xFFA657) }
    val period = 4f * when (mood.speed) {
        "slow" -> 2f
        "fast" -> 0.5f
        else -> 1f
    }
    val (pattern, motion) = patternOf(mood.animation)
    val turn = (seconds / period) * (if (motion == "back") -1f else 1f)
    return (0 until SEGMENTS).map { index ->
        val at = index / SEGMENTS.toFloat()

        // Each pattern, roughly as Nestor plays it; no pattern follows the effect
        when (pattern) {
            "band" -> {
                val centre = if (motion == "bounce") abs((turn % 2f + 2f) % 2f - 1f) else (turn % 1f + 1f) % 1f
                val distance = minOf(abs(at - centre), 1f - abs(at - centre))
                dim(colours.first(), 1f - distance * 4f)
            }
            "gradient", "custom" -> blend(colours, at - if (motion == "none") 0f else turn)
            "blocks" -> colours[((index / 2) + if (motion == "none") 0 else turn.toInt()).mod(colours.size)]
            "wave" -> dim(blend(colours, at), 0.55f + 0.45f * sin(2 * PI.toFloat() * (at - turn)))
            "comet" -> {
                val head = (turn % 1f + 1f) % 1f
                val behind = ((head - at) % 1f + 1f) % 1f
                dim(colours.first(), 1f - behind * 3f)
            }
            "fill" -> if (at <= abs((turn % 2f + 2f) % 2f - 1f)) colours.first() else 0x000000
            "sparkle" -> if (((index * 7919 + (seconds * 6).toInt() * 31) % 11) == 0) 0xFFFFFF
                else dim(colours.first(), 0.35f)
            "ripple" -> dim(blend(colours, abs(at - 0.5f)), 0.5f + 0.5f * sin(2 * PI.toFloat() * (abs(at - 0.5f) - turn)))
            else -> effectColour(mood.effect, colours, at, seconds, period)
        }
    }
}

// What a light shows for an effect at a spot from 0 to 1 and a moment
private fun effectColour(effect: String, colours: List<Int>, at: Float, seconds: Float, period: Float): Int {
    return when (effect) {
        "breathe" -> dim(blend(colours, at), 0.45f + 0.55f * (0.5f + 0.5f * sin(2 * PI.toFloat() * seconds / period)))
        "drift" -> blend(colours, at + seconds / (period * 3f))
        "flicker" -> dim(blend(colours, at), 0.75f + 0.25f * sin(seconds * 23f + at * 40f) * sin(seconds * 7f))
        "lightning" -> if ((seconds % (period * 2f)) < 0.12f) 0xFFFFFF else dim(blend(colours, at), 0.5f)
        "party" -> colours[((seconds * 4f / period).toInt() + (at * colours.size).toInt()) % colours.size]
        else -> blend(colours, at)
    }
}

// A colour as Compose draws it
private fun shown(colour: Int): Color {
    return Color(0xFF000000.toInt() or colour)
}

// The preview: the wall's frame with its 15 segments, and the two lamps, moving with the mood (the lamps dark
// when the mood only goes to the wall, the wall dark when only to the living room)
@Composable
fun MoodPreview(mood: SavedMood, wallLit: Boolean, lampsLit: Boolean, modifier: Modifier = Modifier) {
    var seconds by remember { mutableFloatStateOf(0f) }

    // Move the clock on every frame
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }

        // Until the preview leaves the screen
        while (true) {
            withFrameMillis { now -> seconds = (now - start) / 1000f }
        }
    }
    val frame = stripFrame(mood, seconds)
    val lamp = stripFrame(mood.copy(animation = ""), seconds)[0]
    val brightness = 0.35f + 0.65f * mood.brightness / 100f
    Canvas(modifier.fillMaxWidth().height(150.dp)) {
        val wall = Size(size.width * 0.72f, size.height * 0.62f)
        val corner = Offset((size.width - wall.width) / 2f, 8.dp.toPx())
        drawRoundRect(Color(0x33102C48), corner, wall, CornerRadius(14.dp.toPx()))
        drawSegments(frame.map { if (wallLit) dim(it, brightness) else 0x1A2A3A }, corner, wall)

        // The two lamps under the wall
        for (side in listOf(0.2f, 0.8f)) {
            val centre = Offset(size.width * side, size.height - 22.dp.toPx())
            val glow = if (lampsLit) shown(dim(lamp, brightness)) else Color(0xFF1A2A3A)
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent), centre,
                34.dp.toPx()), 34.dp.toPx(), centre)
            drawCircle(glow, 11.dp.toPx(), centre)
        }
    }
}

// The 15 segments round the frame: up the left side from the bottom left, across the top, then down the right side
private fun DrawScope.drawSegments(colours: List<Int>, corner: Offset, wall: Size) {
    val side = 4  // segments up each side; the other 7 run across the top
    val top = SEGMENTS - side * 2
    val thick = 7.dp.toPx()
    val gap = 3.dp.toPx()

    // Each segment in order round the frame
    colours.forEachIndexed { index, colour ->
        val (start, length) = when {
            index < side -> Pair(Offset(corner.x, corner.y + wall.height - (index + 1) * wall.height / side),
                Size(thick, wall.height / side - gap))
            index < side + top -> Pair(Offset(corner.x + (index - side) * wall.width / top, corner.y),
                Size(wall.width / top - gap, thick))
            else -> Pair(Offset(corner.x + wall.width - thick, corner.y + (index - side - top) * wall.height / side + gap),
                Size(thick, wall.height / side - gap))
        }
        val glow = shown(colour)
        drawRoundRect(glow.copy(alpha = 0.35f), start - Offset(gap, gap), Size(length.width + gap * 2,
            length.height + gap * 2), CornerRadius(thick))
        drawRoundRect(glow, start, length, CornerRadius(thick / 2))
    }
}
