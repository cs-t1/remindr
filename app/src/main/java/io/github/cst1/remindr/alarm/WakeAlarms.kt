package io.github.cst1.remindr.alarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.R
import io.github.cst1.remindr.domain.WakeRules
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

class WakeAlarms(private val context: Context, private val c: AppContainer) {
    private val alarms = context.getSystemService<AlarmManager>()!!
    private val prefs = context.getSharedPreferences("wake", Context.MODE_PRIVATE)

    private fun fireIntent(title: String): PendingIntent = PendingIntent.getForegroundService(
        context, 920,
        Intent(context, AlarmRingService::class.java).setAction(ACTION_RING).putExtra(EXTRA_TITLE, title),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun showIntent(): PendingIntent = PendingIntent.getActivity(
        context, 921, Intent(context, AlarmActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun pageIntent(title: String): PendingIntent {
        val options = android.app.ActivityOptions.makeBasic().apply {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                setPendingIntentCreatorBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }
        }
        return PendingIntent.getActivity(
            context, 922,
            Intent(context, AlarmActivity::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_RING, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            options.toBundle(),
        )
    }

    suspend fun refresh() {
        if (!c.settings.current().wakeAlarms) {
            cancel()
            return
        }
        val snoozeUntil = prefs.getLong(KEY_SNOOZE, 0)
        if (snoozeUntil > System.currentTimeMillis()) return
        val now = Instant.now()
        val next = c.calendar.instances(now.plusSeconds(30), now.plus(Duration.ofHours(48)))
            .filter { !it.allDay && it.begin.isAfter(now.plusSeconds(30)) && WakeRules.isAlarm(it.title, it.calendarName) }
            .minByOrNull { it.begin }
        if (next == null) {
            cancel()
            return
        }
        set(next.begin.toEpochMilli(), next.title)
    }

    fun snooze(title: String, minutes: Long = SNOOZE_MINUTES) {
        val at = System.currentTimeMillis() + minutes * 60_000
        prefs.edit().putLong(KEY_SNOOZE, at).apply()
        set(at, title)
    }

    fun clearSnooze() = prefs.edit().remove(KEY_SNOOZE).apply()

    private fun set(at: Long, title: String) {
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent()), pageIntent(title))
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fireIntent(title))
    }

    private fun cancel() {
        alarms.cancel(pageIntent(""))
        alarms.cancel(fireIntent(""))
    }

    companion object {
        const val ACTION_RING = "remindr.WAKE_RING"
        const val ACTION_STOP = "remindr.WAKE_STOP"
        const val ACTION_SNOOZE = "remindr.WAKE_SNOOZE"
        const val EXTRA_TITLE = "title"
        const val EXTRA_RING = "ring"
        const val SNOOZE_MINUTES = 9L
        private const val KEY_SNOOZE = "snooze_until"
    }
}

class AlarmRingService : Service() {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var title: String = "Wake up"
    private var ringing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = (application as io.github.cst1.remindr.RemindrApp).container
        when (intent?.action) {
            WakeAlarms.ACTION_STOP -> {
                c.wake.clearSnooze()
                stopRinging()
                c.scope.launch { c.wake.refresh() }
                return START_NOT_STICKY
            }
            WakeAlarms.ACTION_SNOOZE -> {
                c.wake.snooze(title)
                stopRinging()
                return START_NOT_STICKY
            }
        }
        if (ringing) return START_NOT_STICKY
        ringing = true
        title = intent?.getStringExtra(WakeAlarms.EXTRA_TITLE)?.ifBlank { null } ?: "Wake up"
        c.wake.clearSnooze()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        startRinging()
        handler.postDelayed({ stopRinging() }, MAX_RING_MS)
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService<NotificationManager>()!!
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Wake-up alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                description = "Alarms from events in your calendars"
            },
        )
        val full = PendingIntent.getActivity(
            this, 930, Intent(this, AlarmActivity::class.java).putExtra(WakeAlarms.EXTRA_TITLE, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(a: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, AlarmRingService::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText("Good morning")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setOngoing(true)
            .addAction(0, "Snooze ${WakeAlarms.SNOOZE_MINUTES} min", action(WakeAlarms.ACTION_SNOOZE, 931))
            .addAction(0, "Stop", action(WakeAlarms.ACTION_STOP, 932))
            .build()
    }

    private fun startRinging() {
        runCatching {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@AlarmRingService, uri)
                isLooping = true
                prepare()
                start()
            }
        }
        getSystemService<VibratorManager>()?.defaultVibrator?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 1400), 0),
            android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM),
        )
    }

    private fun stopRinging() {
        ringing = false
        handler.removeCallbacksAndMessages(null)
        runCatching { player?.stop(); player?.release() }
        player = null
        getSystemService<VibratorManager>()?.defaultVibrator?.cancel()
        sendBroadcast(Intent(AlarmActivity.ACTION_FINISH).setPackage(packageName))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { player?.release() }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "wake"
        const val NOTIFICATION_ID = 20
        const val MAX_RING_MS = 10 * 60_000L
    }
}
