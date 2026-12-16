// Today's sleep, energy and steps from Samsung Health, and how they read: words for the scores and John's mood for
// the energy score (the reading itself is in SamsungHealth.kt, which is Samsung's SDK or a stand-in without it)
package io.github.adenkushnir.datebook.health
import java.time.Duration
import java.time.LocalTime
const val SAMSUNG_HEALTH_APP = "com.sec.android.app.shealth"
const val STEPS_GOAL = 10_000

// Whether Datebook can read Samsung Health: it can, it hasn't been allowed yet, Samsung Health is missing or too
// old, or this build has no Samsung SDK
enum class HealthState {
    CONNECTED,
    NOT_ALLOWED,
    MISSING,
    NO_SDK,
}

// Last night's sleep: its score (null when the watch didn't give one), bedtime, wake-up and time asleep
data class NightSleep(val score: Int?, val bedtime: LocalTime?, val wake: LocalTime?, val asleep: Duration?)

// Today's numbers, any of which may not be in yet (null)
data class HealthToday(val state: HealthState, val sleep: NightSleep? = null, val energy: Int? = null,
    val steps: Long? = null, val stepsGoal: Int = STEPS_GOAL)

// John's mood for an energy score, with its picture name part
enum class Mood(val part: String, val word: String) {
    GREAT("great", "Great"),
    GOOD("good", "Good"),
    OK("ok", "OK"),
    LOW("low", "Low"),
    NONE("none", "Not in yet"),
}

// John's mood for an energy score (none when it isn't in)
fun moodFor(energy: Int?): Mood {
    // Pick the mood for the score's band
    return when {
        energy == null -> Mood.NONE
        energy >= 85 -> Mood.GREAT
        energy >= 70 -> Mood.GOOD
        energy >= 55 -> Mood.OK
        else -> Mood.LOW
    }
}

// A sleep score in a word, like Samsung Health's bands
fun sleepWord(score: Int?): String {
    // Pick the word for the score's band
    return when {
        score == null -> "Not in yet"
        score >= 90 -> "Excellent"
        score >= 70 -> "Good"
        score >= 50 -> "Fair"
        else -> "Low"
    }
}

// Time asleep like "7h 32m asleep"
fun asleepText(asleep: Duration?): String {
    // Nothing to say without a night
    if (asleep == null) {
        return "–"
    }
    return "${asleep.toHours()}h ${asleep.toMinutesPart()}m asleep"
}
