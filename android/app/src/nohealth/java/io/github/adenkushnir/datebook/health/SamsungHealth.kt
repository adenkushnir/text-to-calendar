// The stand-in for Samsung Health when this build has no Samsung SDK file in app/libs: nothing can be read
package io.github.adenkushnir.datebook.health
import android.app.Activity
import android.content.Context
import java.time.LocalDate

// Samsung Health without its SDK: always "no SDK"
object SamsungHealth {
    // Nothing to read without the SDK
    suspend fun readToday(context: Context, today: LocalDate): HealthToday {
        return HealthToday(HealthState.NO_SDK)
    }

    // Nothing to connect to without the SDK
    suspend fun connect(activity: Activity): Boolean {
        return false
    }
}
