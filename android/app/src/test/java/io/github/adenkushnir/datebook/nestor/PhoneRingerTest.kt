// Tests for ringing the phone when John is asked where it is: who may ask, one ring per request, full volume, and the
// ways it stops
package io.github.adenkushnir.datebook.nestor
import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.Vibrator
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

// Asks the phone to ring and checks what it does
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneRingerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val vibrator = context.getSystemService(Vibrator::class.java)

    // Each test starts with a quiet alarm volume
    @Before
    fun quiet() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
    }

    // Tell the app a volume changed, the way Android does
    private fun volumeChanged(stream: Int, before: Int, now: Int) {
        context.sendBroadcast(Intent("android.media.VOLUME_CHANGED_ACTION")
            .putExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", stream)
            .putExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", before)
            .putExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", now))
        shadowOf(Looper.getMainLooper()).idle()
    }

    // An unpaired phone never rings; a paired one rings once per request, even when it arrives twice
    @Test
    fun ringsOncePerRequest() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        perform(context, "ring", "a1", "")  // not paired in this test
        assertNull(shadowOf(alarms).nextScheduledAlarm)
        assertTrue(askToRing(context, "a1", paired = true))
        assertNotNull(shadowOf(alarms).nextScheduledAlarm)
        assertFalse(askToRing(context, "a1", paired = true))
        assertTrue(askToRing(context, "b2", paired = true))
        assertFalse(askToRing(context, "", paired = true))
    }

    // The alarm starts the ringing service
    @Test
    fun alarmStartsTheService() {
        RingReceiver().onReceive(context, Intent())
        assertEquals(RingService::class.java.name, shadowOf(context).nextStartedService.component?.className)
    }

    // It rings at full volume with vibration, and its own volume change doesn't stop it; a button does, and puts the
    // volume back
    @Test
    fun volumeButtonStopsIt() {
        val service = Robolectric.buildService(RingService::class.java).create().startCommand(0, 1)
        val loudest = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        assertEquals(loudest, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertTrue(shadowOf(vibrator).isVibrating)
        assertNotNull(shadowOf(service.get()).lastForegroundNotification)
        volumeChanged(AudioManager.STREAM_ALARM, 2, loudest)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        volumeChanged(AudioManager.STREAM_MUSIC, 5, 6)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertTrue(shadowOf(vibrator).isCancelled)
    }

    // Nobody stops it: it gives up after 2 minutes, and asking again meanwhile starts the 2 minutes over
    @Test
    fun givesUpAfterTwoMinutes() {
        val service = Robolectric.buildService(RingService::class.java).create().startCommand(0, 1)
        shadowOf(Looper.getMainLooper()).idleFor(90, TimeUnit.SECONDS)
        service.startCommand(0, 2)
        shadowOf(Looper.getMainLooper()).idleFor(90, TimeUnit.SECONDS)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        shadowOf(Looper.getMainLooper()).idleFor(31, TimeUnit.SECONDS)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    // Cut off while ringing, the volume is put back when Datebook next starts; without Firebase there's no push address
    @Test
    fun volumeIsPutBackAfterACutOff() {
        context.getSharedPreferences("datebook-ringer", Context.MODE_PRIVATE).edit().putInt("volume", 3).commit()
        restoreAlarmVolume(context)
        assertEquals(3, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        restoreAlarmVolume(context)
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertNull(pushAddress(context))
    }
}
