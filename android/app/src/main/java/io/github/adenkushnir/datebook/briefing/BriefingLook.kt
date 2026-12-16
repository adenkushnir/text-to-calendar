// The Daily briefing's soft-glass look, shared by the widget and its card: the glass colours, each ring's colour
// (energy's follows John's mood) and how full a ring is
package io.github.adenkushnir.datebook.briefing
import io.github.adenkushnir.datebook.health.Mood
const val GLASS_TOP = 0xFF3D7C70.toInt()  // teal, top left
const val GLASS_MIDDLE = 0xFF446985.toInt()  // blue
const val GLASS_BOTTOM = 0xFF57488A.toInt()  // violet, bottom right
const val SLEEP_RING = 0xFF6CD0F5.toInt()
const val STEPS_RING = 0xFFC69BFF.toInt()
const val ALERT_INK = 0xFFFFE6AE.toInt()
const val ALERT_GLASS = 0x33FFD678

// The energy ring's colour for John's mood: greens when it's good, amber for OK, blue when low, grey with no score
fun energyColour(mood: Mood): Int {
    // Pick the colour for the mood
    return when (mood) {
        Mood.GREAT -> 0xFF86E35C.toInt()
        Mood.GOOD -> 0xFF5FCC6C.toInt()
        Mood.OK -> 0xFFF2C94C.toInt()
        Mood.LOW -> 0xFF80B5F0.toInt()
        Mood.NONE -> 0xFFBAC4D3.toInt()
    }
}

// How full a ring is (0 to 1) for a value out of a whole; empty when the value isn't in
fun ringShare(value: Number?, whole: Number): Float {
    // No value, or no whole to share it out of, is an empty ring
    if (value == null || whole.toFloat() <= 0f) {
        return 0f
    }
    return (value.toFloat() / whole.toFloat()).coerceIn(0f, 1f)
}
