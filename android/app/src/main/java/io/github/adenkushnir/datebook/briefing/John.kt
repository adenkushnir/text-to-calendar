// John in his apartment for the Daily briefing card: one picture for each energy mood at each of the day's six
// lights (made by design/make_john_buddy.py), and where John is in it so the card can crop around him
package io.github.adenkushnir.datebook.briefing
import io.github.adenkushnir.datebook.R
import io.github.adenkushnir.datebook.health.Mood
import io.github.adenkushnir.datebook.scenery.Light
private val JOHN = mapOf(
    Pair(Mood.GREAT, Light.NIGHT) to R.drawable.john_great_night,
    Pair(Mood.GREAT, Light.BLUE_HOUR) to R.drawable.john_great_bluehour,
    Pair(Mood.GREAT, Light.MORNING) to R.drawable.john_great_morning,
    Pair(Mood.GREAT, Light.MIDDAY) to R.drawable.john_great_midday,
    Pair(Mood.GREAT, Light.GOLDEN) to R.drawable.john_great_golden,
    Pair(Mood.GREAT, Light.SUNSET) to R.drawable.john_great_sunset,
    Pair(Mood.GOOD, Light.NIGHT) to R.drawable.john_good_night,
    Pair(Mood.GOOD, Light.BLUE_HOUR) to R.drawable.john_good_bluehour,
    Pair(Mood.GOOD, Light.MORNING) to R.drawable.john_good_morning,
    Pair(Mood.GOOD, Light.MIDDAY) to R.drawable.john_good_midday,
    Pair(Mood.GOOD, Light.GOLDEN) to R.drawable.john_good_golden,
    Pair(Mood.GOOD, Light.SUNSET) to R.drawable.john_good_sunset,
    Pair(Mood.OK, Light.NIGHT) to R.drawable.john_ok_night,
    Pair(Mood.OK, Light.BLUE_HOUR) to R.drawable.john_ok_bluehour,
    Pair(Mood.OK, Light.MORNING) to R.drawable.john_ok_morning,
    Pair(Mood.OK, Light.MIDDAY) to R.drawable.john_ok_midday,
    Pair(Mood.OK, Light.GOLDEN) to R.drawable.john_ok_golden,
    Pair(Mood.OK, Light.SUNSET) to R.drawable.john_ok_sunset,
    Pair(Mood.LOW, Light.NIGHT) to R.drawable.john_low_night,
    Pair(Mood.LOW, Light.BLUE_HOUR) to R.drawable.john_low_bluehour,
    Pair(Mood.LOW, Light.MORNING) to R.drawable.john_low_morning,
    Pair(Mood.LOW, Light.MIDDAY) to R.drawable.john_low_midday,
    Pair(Mood.LOW, Light.GOLDEN) to R.drawable.john_low_golden,
    Pair(Mood.LOW, Light.SUNSET) to R.drawable.john_low_sunset,
    Pair(Mood.NONE, Light.NIGHT) to R.drawable.john_none_night,
    Pair(Mood.NONE, Light.BLUE_HOUR) to R.drawable.john_none_bluehour,
    Pair(Mood.NONE, Light.MORNING) to R.drawable.john_none_morning,
    Pair(Mood.NONE, Light.MIDDAY) to R.drawable.john_none_midday,
    Pair(Mood.NONE, Light.GOLDEN) to R.drawable.john_none_golden,
    Pair(Mood.NONE, Light.SUNSET) to R.drawable.john_none_sunset,
)

// Where John is in a picture, as shares of its width and height (0 to 1): standing mid-room, slumped on the sofa, or
// asleep in bed on the left
data class JohnSpot(val across: Float, val down: Float)

// John's picture for a mood at a light
fun johnPicture(mood: Mood, light: Light): Int {
    return JOHN.getValue(Pair(mood, light))
}

// Where John is for a mood (the pictures keep him in the same place all day)
fun johnSpot(mood: Mood): JohnSpot {
    // He stands for the first three, sits on the sofa when low, and is in bed with no score
    return when (mood) {
        Mood.GREAT, Mood.GOOD -> JohnSpot(0.5f, 0.36f)
        Mood.OK -> JohnSpot(0.5f, 0.46f)
        Mood.LOW -> JohnSpot(0.5f, 0.5f)
        Mood.NONE -> JohnSpot(0.12f, 0.58f)
    }
}
