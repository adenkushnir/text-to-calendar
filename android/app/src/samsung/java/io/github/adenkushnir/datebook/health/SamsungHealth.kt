// Reads today's sleep score, energy score and steps from Samsung Health through Samsung's Health Data SDK (developer
// mode, read only), and asks for permission to
package io.github.adenkushnir.datebook.health
import android.app.Activity
import android.content.Context
import android.util.Log
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.error.HealthDataException
import com.samsung.android.sdk.health.data.error.ResolvablePlatformException
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.LocalDateFilter
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
private const val NIGHT_FROM_HOUR = 18L  // last night's sleep is looked for from 6 PM yesterday
private const val MAIN_SLEEP_MINUTES = 180L  // shorter sleeps count as naps
private val PERMISSIONS = setOf(Permission.of(DataTypes.SLEEP, AccessType.READ),
    Permission.of(DataTypes.ENERGY_SCORE, AccessType.READ), Permission.of(DataTypes.STEPS, AccessType.READ))

// Samsung Health through Samsung's SDK
object SamsungHealth {
    // Today's numbers, or the reason there are none; reads off the main thread
    suspend fun readToday(context: Context, today: LocalDate): HealthToday = withContext(Dispatchers.IO) {
        // Samsung Health can be missing, too old or not allowed; any of those gives no numbers
        try {
            val store = HealthDataService.getStore(context.applicationContext)

            // Ask nothing until Datebook has been allowed
            if (!store.getGrantedPermissions(PERMISSIONS).containsAll(PERMISSIONS)) {
                return@withContext HealthToday(HealthState.NOT_ALLOWED)
            }
            HealthToday(HealthState.CONNECTED, lastNight(store, today), energyScore(store, today),
                stepsToday(store, today))
        } catch (error: ResolvablePlatformException) {  // Samsung Health missing or out of date
            Log.w("Datebook", "Samsung Health needs fixing: ${error.message}")
            HealthToday(HealthState.MISSING)
        } catch (error: HealthDataException) {  // not allowed, or Samsung Health not ready
            Log.w("Datebook", "Samsung Health read failed: ${error.message}")
            HealthToday(HealthState.NOT_ALLOWED)
        }
    }

    // Ask to read sleep, energy and steps (Samsung Health shows its own screen); true when allowed
    suspend fun connect(activity: Activity): Boolean {
        // A missing or old Samsung Health opens its store page instead
        try {
            val store = HealthDataService.getStore(activity.applicationContext)
            store.requestPermissions(PERMISSIONS, activity)
            return store.getGrantedPermissions(PERMISSIONS).containsAll(PERMISSIONS)
        } catch (error: ResolvablePlatformException) {  // Samsung Health missing or out of date
            error.resolve(activity)
            return false
        } catch (error: HealthDataException) {  // refused or not ready
            Log.w("Datebook", "Samsung Health connect failed: ${error.message}")
            return false
        }
    }
}

// Last night's main sleep (the latest one at least 3 hours long, else the latest of any length), or null
private suspend fun lastNight(store: HealthDataStore, today: LocalDate): NightSleep? {
    val from = today.minusDays(1).atStartOfDay().plusHours(NIGHT_FROM_HOUR)
    val request = DataTypes.SLEEP.readDataRequestBuilder
        .setLocalTimeFilter(LocalTimeFilter.of(from, LocalDateTime.now())).build()
    val sleeps = store.readData(request).dataList
    val main = sleeps.filter { (it.getValue(DataType.SleepType.DURATION)?.toMinutes() ?: 0) >= MAIN_SLEEP_MINUTES }
        .maxByOrNull { it.endTime ?: it.startTime } ?: sleeps.maxByOrNull { it.endTime ?: it.startTime } ?: return null
    val zone = main.zoneOffset ?: ZoneId.systemDefault()
    return NightSleep(main.getValue(DataType.SleepType.SLEEP_SCORE), main.startTime.atZone(zone).toLocalTime(),
        main.endTime?.atZone(zone)?.toLocalTime(), main.getValue(DataType.SleepType.DURATION))
}

// Today's energy score, or null before Samsung Health has worked it out
private suspend fun energyScore(store: HealthDataStore, today: LocalDate): Int? {
    val request = DataTypes.ENERGY_SCORE.readDataRequestBuilder
        .setLocalDateFilter(LocalDateFilter.of(today, today.plusDays(1))).build()
    val latest = store.readData(request).dataList.maxByOrNull { it.startTime } ?: return null
    return (latest.getValue(DataType.EnergyScoreType.ENERGY_SCORE) as Number?)?.toInt()
}

// Steps from midnight until now
private suspend fun stepsToday(store: HealthDataStore, today: LocalDate): Long? {
    val request = DataType.StepsType.TOTAL.requestBuilder
        .setLocalTimeFilter(LocalTimeFilter.of(today.atStartOfDay(), LocalDateTime.now())).build()
    return store.aggregateData(request).dataList.mapNotNull { it.value }.sum()
}
