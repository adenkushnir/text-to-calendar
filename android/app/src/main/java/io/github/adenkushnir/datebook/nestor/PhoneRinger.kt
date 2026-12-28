// Rings this phone so it can be found when John is asked "where is my phone?": at full alarm volume even on silent,
// with vibration, for up to 2 minutes or until a volume button is pressed. Asked for by Nestor over the Wi-Fi, or
// anywhere with internet through Google's push service (Firebase, when it's set up)
package io.github.adenkushnir.datebook.nestor
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.github.adenkushnir.datebook.R
import java.util.concurrent.TimeUnit
private const val TAG = "Datebook"
private const val RING_CHANNEL = "find-my-phone"
private const val RING_NOTIFICATION = 7301
const val RING_MILLIS = 2 * 60_000L
private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
private const val VOLUME_STREAM = "android.media.EXTRA_VOLUME_STREAM_TYPE"
private const val VOLUME_NOW = "android.media.EXTRA_VOLUME_STREAM_VALUE"
private const val VOLUME_BEFORE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"

// What the ringer remembers: the last request (one can arrive both by Wi-Fi and by push) and the alarm volume to put
// back
private fun ringPrefs(context: Context) = context.getSharedPreferences("datebook-ringer", Context.MODE_PRIVATE)

// Start ringing for a request from Nestor; returns false when it's been seen already or Datebook isn't paired. It goes
// through an alarm set for now, because Android only lets an app in the background start ringing from an alarm
fun askToRing(context: Context, ringId: String, paired: Boolean = NestorSettings(context).token() != null): Boolean {
    val prefs = ringPrefs(context)

    // One request rings once, and only a paired Nestor may ask
    if (ringId.isBlank() || ringId == prefs.getString("last", null) || !paired) {
        return false
    }
    prefs.edit().putString("last", ringId).apply()
    val alarms = context.getSystemService(AlarmManager::class.java)
    val ring = PendingIntent.getBroadcast(context, 0, Intent(context, RingReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // Android 12 can refuse exact alarms; then try to ring straight away
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(System.currentTimeMillis(), null), ring)
    } else {
        startRinging(context)
    }
    Log.i(TAG, "ringer: asked to ring")
    return true
}

// Start the service that rings (Android may refuse when it thinks the app is in the background)
private fun startRinging(context: Context) {
    runCatching { ContextCompat.startForegroundService(context, Intent(context, RingService::class.java)) }
        .onFailure { Log.w(TAG, "ringer: couldn't start: ${it.message}") }
}

// Put the alarm volume back if the last ringing was cut off before it could (Datebook was stopped, for example)
fun restoreAlarmVolume(context: Context) {
    val prefs = ringPrefs(context)
    val before = prefs.getInt("volume", -1)

    // Nothing to put back
    if (before < 0) {
        return
    }
    val audio = context.getSystemService(AudioManager::class.java)
    runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, before, 0) }
    prefs.edit().remove("volume").apply()
}

// Where Google can reach this phone, or null when Firebase isn't set up in this build or can't be reached (waits, so
// call it off the main thread)
fun pushAddress(context: Context): String? {
    // Without google-services.json there's no Firebase app
    if (FirebaseApp.getApps(context).isEmpty()) {
        return null
    }
    return runCatching { Tasks.await(FirebaseMessaging.getInstance().token, 30, TimeUnit.SECONDS) }
        .onFailure { Log.w(TAG, "ringer: no push address: ${it.message}") }.getOrNull()
}

// The alarm went off: ring
class RingReceiver : BroadcastReceiver() {
    // Start the ringing service
    override fun onReceive(context: Context, intent: Intent) {
        startRinging(context)
    }
}

// Messages from Nestor that come through Google, anywhere with internet
class PushReceiver : FirebaseMessagingService() {
    // The only message there is asks the phone to ring
    override fun onMessageReceived(message: RemoteMessage) {
        // Anything else is ignored
        if (message.data["action"] == "ring") {
            askToRing(applicationContext, message.data["id"].orEmpty())
        }
    }

    // Google gave this phone a new address: tell Nestor
    override fun onNewToken(token: String) {
        NestorLink.pushChanged()
    }
}

// Rings until a volume button is pressed or the time is up
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val timeUp = Runnable { stopRinging("time up") }
    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private var ringing = false
    private val volumeWatcher = object : BroadcastReceiver() {
        // A volume button can also show up as a changed volume; Datebook turning its own ringing up doesn't count
        override fun onReceive(context: Context, intent: Intent) {
            val stream = intent.getIntExtra(VOLUME_STREAM, -1)
            val now = intent.getIntExtra(VOLUME_NOW, -1)
            val ours = stream == AudioManager.STREAM_ALARM && now == loudest()

            // Only a real change stops the ringing
            if (!ours && now != intent.getIntExtra(VOLUME_BEFORE, -1)) {
                stopRinging("volume button")
            }
        }
    }

    // Nothing binds to this service
    override fun onBind(intent: Intent?): IBinder? = null

    // Start ringing, or give a ringing phone another 2 minutes
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, RING_NOTIFICATION, notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        handler.removeCallbacks(timeUp)
        handler.postDelayed(timeUp, RING_MILLIS)

        // One ringing at a time
        if (!ringing) {
            ringing = true
            turnUp()
            playSound()
            vibrate()
            listenForButtons()
            Log.i(TAG, "ringer: ringing")
        }
        return START_NOT_STICKY
    }

    // Android is stopping the service: leave nothing ringing
    override fun onDestroy() {
        stopRinging("stopped")
        super.onDestroy()
    }

    // The loudest the alarm volume goes
    private fun loudest(): Int {
        return getSystemService(AudioManager::class.java).getStreamMaxVolume(AudioManager.STREAM_ALARM)
    }

    // Turn the alarm volume all the way up (it sounds on silent too), remembering what it was
    private fun turnUp() {
        val audio = getSystemService(AudioManager::class.java)
        val prefs = ringPrefs(this)

        // A volume still waiting to be put back is the real one
        if (!prefs.contains("volume")) {
            prefs.edit().putInt("volume", audio.getStreamVolume(AudioManager.STREAM_ALARM)).commit()
        }
        runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, loudest(), 0) }
            .onFailure { Log.w(TAG, "ringer: couldn't turn the volume up: ${it.message}") }
    }

    // Play the phone's alarm sound over and over (its ringtone when there's no alarm sound)
    private fun playSound() {
        // Each sound in turn until one plays
        for (type in listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE)) {
            val sound = RingtoneManager.getActualDefaultRingtoneUri(this, type) ?: RingtoneManager.getDefaultUri(type)
            val attempt = MediaPlayer()

            // A sound that can't be read moves on to the next
            try {
                attempt.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                attempt.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
                attempt.setDataSource(this, sound)
                attempt.isLooping = true
                attempt.prepare()
                attempt.start()
                player = attempt
                return
            } catch (error: Exception) {
                Log.w(TAG, "ringer: couldn't play a sound: ${error.message}")
                attempt.release()
            }
        }
    }

    // Vibrate in long pulses until stopped, as an alarm so silent mode doesn't block it
    private fun vibrate() {
        val vibrator = getSystemService(Vibrator::class.java)
        val pulses = VibrationEffect.createWaveform(longArrayOf(0, 800, 400), 0)

        // Newer Android has its own way to say it's an alarm
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(pulses, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            vibrator.vibrate(pulses, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    // Get the volume buttons while ringing, even with the screen off: Android gives them to whatever is playing
    private fun listenForButtons() {
        val buttons = object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 1, 1) {
            // Either button stops it (0 is a button being let go)
            override fun onAdjustVolume(direction: Int) {
                if (direction != 0) {
                    handler.post { stopRinging("volume button") }
                }
            }
        }
        session = MediaSession(this, "Datebook ringer").apply {
            setCallback(object : MediaSession.Callback() {}, handler)  // without one, Android drops the buttons
            setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            setPlaybackToRemote(buttons)
            isActive = true
        }
        ContextCompat.registerReceiver(this, volumeWatcher, IntentFilter(VOLUME_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    // Stop the sound and vibration, and put the alarm volume back
    private fun stopRinging(why: String) {
        // Already stopped
        if (!ringing) {
            return
        }
        ringing = false
        Log.i(TAG, "ringer: stopped ($why)")
        handler.removeCallbacks(timeUp)
        unregisterReceiver(volumeWatcher)
        session?.release()
        session = null
        runCatching { player?.stop() }
        player?.release()
        player = null
        getSystemService(Vibrator::class.java).cancel()
        restoreAlarmVolume(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // The quiet notification Android asks for while it rings
    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(RING_CHANNEL, "Find my phone", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, RING_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_datebook)
            .setContentTitle("John is ringing your phone")
            .setContentText("Press a volume button to stop.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .build()
    }
}
