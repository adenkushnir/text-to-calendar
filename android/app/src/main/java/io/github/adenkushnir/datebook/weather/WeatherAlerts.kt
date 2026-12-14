// Severe weather alerts for Home from the US National Weather Service (free, no key): the most serious one active
// now, like "Gale Warning until Tue 6 AM"; kept on the phone for half an hour, and only the place, rounded to about a
// kilometre, is sent
package io.github.adenkushnir.datebook.weather
import android.content.Context
import android.util.Log
import com.fasterxml.jackson.databind.ObjectMapper
import io.github.adenkushnir.datebook.places.TravelSettings
import io.github.adenkushnir.datebook.scenery.SunPlace
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
private const val ALERTS_FRESH_MILLIS = 30 * 60 * 1000L
private const val AGENT = "Datebook personal calendar app"  // the weather service asks every app to name itself
private val ALERT_MAPPER = ObjectMapper()
private val SEVERITIES = listOf("Extreme", "Severe", "Moderate", "Minor")  // most serious first
private val SAME_DAY = DateTimeFormatter.ofPattern("h a", Locale.US)
private val OTHER_DAY = DateTimeFormatter.ofPattern("EEE h a", Locale.US)

// One active alert: its name ("Gale Warning"), how serious it is, and when it ends (null when the service doesn't say)
data class WeatherAlert(val event: String, val severity: String, val ends: ZonedDateTime?)

// The weather service's address for the alerts active at a place, rounded to 2 decimals
fun alertsUrl(lat: Double, lng: Double): String {
    return String.format(Locale.US, "https://api.weather.gov/alerts/active?point=%.2f,%.2f", lat, lng)
}

// Read the weather service's reply into its alerts, most serious first (empty when it can't be read)
fun parseAlerts(json: String, zone: ZoneId): List<WeatherAlert> {
    // A broken or unexpected reply gives no alerts
    return try {
        ALERT_MAPPER.readTree(json).path("features").map { feature ->
            val properties = feature.path("properties")
            val end = properties.path("ends").asText("").ifBlank { properties.path("expires").asText("") }
            WeatherAlert(properties.path("event").asText(""), properties.path("severity").asText(""),
                runCatching { OffsetDateTime.parse(end).atZoneSameInstant(zone) }.getOrNull())
        }.filter { it.event.isNotBlank() }.sortedBy { severityRank(it.severity) }
    } catch (error: Exception) {  // not JSON, or not the shape expected
        emptyList()
    }
}

// Where a severity ranks, most serious first (unknown ones last)
private fun severityRank(severity: String): Int {
    val rank = SEVERITIES.indexOf(severity)
    return if (rank < 0) SEVERITIES.size else rank
}

// An alert in words: "Gale Warning until 6 PM" when it ends today, "… until Tue 6 AM" later, or just its name
fun alertText(alert: WeatherAlert, now: ZonedDateTime): String {
    val ends = alert.ends ?: return alert.event
    val time = if (ends.toLocalDate() == now.toLocalDate()) ends.format(SAME_DAY) else ends.format(OTHER_DAY)
    return "${alert.event} until $time"
}

// The most serious alert at Home now, or null when there's none (or the service can't be reached and nothing is
// saved); waits on the network, so call it off the main thread
fun homeAlert(context: Context, nowMillis: Long, zone: ZoneId): WeatherAlert? {
    val prefs = context.getSharedPreferences("datebook-weather-alerts", Context.MODE_PRIVATE)

    // Ask again when the saved answer is over half an hour old; keep the old one if that fails
    if (nowMillis - prefs.getLong("fetched", 0) > ALERTS_FRESH_MILLIS) {
        val (lat, lng) = SunPlace(context).find(TravelSettings(context).home(), zone)
        val reply = downloadAlerts(alertsUrl(lat, lng))

        // Only a reply counts; a failed download keeps the saved one
        if (reply != null) {
            prefs.edit().putString("reply", reply).putLong("fetched", nowMillis).apply()
        }
    }
    val now = ZonedDateTime.now(zone)
    return parseAlerts(prefs.getString("reply", null) ?: return null, zone)
        .firstOrNull { it.ends == null || it.ends.isAfter(now) }
}

// Download the alerts reply, or null on any failure (logged)
private fun downloadAlerts(url: String): String? {
    val connection = URL(url).openConnection() as HttpURLConnection

    // Any network or server problem gives no reply
    return try {
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.setRequestProperty("User-Agent", AGENT)
        connection.setRequestProperty("Accept", "application/geo+json")
        check(connection.responseCode in 200..299) { "weather service error ${connection.responseCode}" }
        connection.inputStream.bufferedReader().use { it.readText() }
    } catch (error: Exception) {  // no internet, outside the US, or a refused request
        Log.w("Datebook", "weather alerts download failed: ${error.message}")
        null
    } finally {
        connection.disconnect()
    }
}
