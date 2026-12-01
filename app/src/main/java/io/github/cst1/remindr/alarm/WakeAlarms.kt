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
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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

    data class NextAlarm(val eventId: Long, val at: Instant, val end: Instant, val title: String, val recurring: Boolean, val writable: Boolean)

    private fun skipped(): Set<String> = prefs.getStringSet(KEY_SKIP, emptySet()) ?: emptySet()

    suspend fun next(): NextAlarm? {
        if (!c.settings.current().wakeAlarms) return null
        val now = Instant.now()
        val skip = skipped()
        return c.calendar.instances(now.plusSeconds(30), now.plus(Duration.ofHours(48)))
            .filter { !it.allDay && it.begin.isAfter(now.plusSeconds(30)) && WakeRules.isAlarm(it.title, it.calendarName) }
            .filter { "${it.eventId}@${it.begin.toEpochMilli()}" !in skip }
            .minByOrNull { it.begin }
            ?.let { NextAlarm(it.eventId, it.begin, it.end, it.title, it.recurring, it.writable) }
    }

    suspend fun override(alarm: NextAlarm?, at: java.time.LocalDateTime) {
        if (alarm != null && !alarm.recurring && alarm.writable) {
            val length = Duration.between(alarm.at, alarm.end).coerceAtLeast(Duration.ofMinutes(5))
            c.calendar.move(alarm.eventId, at, at.plus(length))
        } else {
            alarm?.let { prefs.edit().putStringSet(KEY_SKIP, skipped() + "${it.eventId}@${it.at.toEpochMilli()}").apply() }
            val calId = c.calendar.resolve("Alarms", emptyList(), c.settings.current().defaultCalendarId) ?: return
            c.calendar.insert(
                io.github.cst1.remindr.data.calendar.NewEvent(
                    calendarId = calId, title = "⏰ Wake up", start = at, end = at.plusMinutes(10), allDay = false, alertMinutes = null,
                ),
            )
        }
        clearSnooze()
        refresh()
    }

    suspend fun refresh() {
        if (!c.settings.current().wakeAlarms) {
            cancel()
            return
        }
        val snoozeUntil = prefs.getLong(KEY_SNOOZE, 0)
        if (snoozeUntil > System.currentTimeMillis()) return
        val next = next()
        if (next == null) {
            cancel()
            return
        }
        set(next.at.toEpochMilli(), next.title)
    }

    fun snooze(title: String, minutes: Long = SNOOZE_MINUTES) {
        val at = System.currentTimeMillis() + minutes * 60_000
        prefs.edit().putLong(KEY_SNOOZE, at).apply()
        set(at, title)
    }

    fun clearSnooze() = prefs.edit().remove(KEY_SNOOZE).apply()

    private fun set(at: Long, title: String) {
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent()), fireIntent(title))
    }

    private fun cancel() = alarms.cancel(fireIntent(""))

    companion object {
        const val ACTION_RING = "remindr.WAKE_RING"
        const val ACTION_STOP = "remindr.WAKE_STOP"
        const val ACTION_SNOOZE = "remindr.WAKE_SNOOZE"
        const val EXTRA_TITLE = "title"
        const val SNOOZE_MINUTES = 9L
        private const val KEY_SNOOZE = "snooze_until"
        private const val KEY_SKIP = "skip"
    }
}

class AlarmRingService : Service() {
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
        val alarm = notification()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, holder(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        getSystemService<NotificationManager>()!!.notify(ALARM_ID, alarm)
        handler.postDelayed({ stopRinging() }, MAX_RING_MS)
        return START_NOT_STICKY
    }

    private fun holder(): Notification {
        val nm = getSystemService<NotificationManager>()!!
        nm.createNotificationChannel(NotificationChannel(HOLDER_CHANNEL, "Alarm service", NotificationManager.IMPORTANCE_MIN))
        return NotificationCompat.Builder(this, HOLDER_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Alarm ringing")
            .setSilent(true)
            .build()
    }

    private fun notification(): Notification {
        val nm = getSystemService<NotificationManager>()!!
        OLD_CHANNELS.forEach(nm::deleteNotificationChannel)
        val sound = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Wake-up alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 400, 600)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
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
            .apply { flags = flags or Notification.FLAG_INSISTENT }
    }

    private fun stopRinging() {
        ringing = false
        handler.removeCallbacksAndMessages(null)
        getSystemService<NotificationManager>()?.cancel(ALARM_ID)
        sendBroadcast(Intent(AlarmActivity.ACTION_FINISH).setPackage(packageName))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }


    companion object {
        const val CHANNEL = "wake_ring"
        val OLD_CHANNELS = listOf("wake", "wake_alarm")
        const val NOTIFICATION_ID = 20
        const val ALARM_ID = 21
        const val HOLDER_CHANNEL = "alarm_service"
        const val MAX_RING_MS = 10 * 60_000L
    }
}
