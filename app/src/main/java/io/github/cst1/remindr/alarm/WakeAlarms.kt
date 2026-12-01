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
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.MainActivity
import io.github.cst1.remindr.R
import io.github.cst1.remindr.data.calendar.NewEvent
import io.github.cst1.remindr.data.settings.AppSettings
import io.github.cst1.remindr.domain.Activity
import io.github.cst1.remindr.domain.DayDigest
import io.github.cst1.remindr.domain.WakePlan
import io.github.cst1.remindr.domain.WakePlanner
import io.github.cst1.remindr.domain.WakeRules
import io.github.cst1.remindr.notify.Notifications
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class WakeAlarms(private val context: Context, private val c: AppContainer) {
    private val alarms = context.getSystemService<AlarmManager>()!!
    private val prefs = context.getSharedPreferences("wake", Context.MODE_PRIVATE)

    private fun fireIntent(title: String): PendingIntent = PendingIntent.getForegroundService(
        context, 920,
        Intent(context, AlarmRingService::class.java).setAction(ACTION_RING).putExtra(EXTRA_TITLE, title),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun showIntent(): PendingIntent = PendingIntent.getActivity(
        context, 922, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun prepIntent(): PendingIntent = PendingIntent.getForegroundService(
        context, 923, Intent(context, WakeWorkService::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun planIntent(): PendingIntent = PendingIntent.getForegroundService(
        context, 924, Intent(context, WakeWorkService::class.java).setAction(ACTION_PLAN),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    data class AutoAlarm(val title: String, val text: String, val keptOwn: Boolean = false)

    private fun isAuto(event: io.github.cst1.remindr.data.calendar.CalendarEvent): Boolean =
        event.description?.contains(AUTO_MARK) == true && event.begin.toEpochMilli() == prefs.getLong(KEY_AUTO_AT, -1)

    private val planning = Mutex()
    private val _planningAlarm = MutableStateFlow(false)
    val planningAlarm: StateFlow<Boolean> = _planningAlarm

    private fun wakeUpAt(at: Long) {
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, planIntent())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, planIntent())
    }

    private fun schedulePlan(settings: AppSettings) {
        if (!settings.wakeAlarms || !settings.autoAlarm) {
            alarms.cancel(planIntent())
            return
        }
        val time = LocalTime.of(settings.autoAlarmMinute / 60 % 24, settings.autoAlarmMinute % 60)
        var next = LocalDate.now().atTime(time)
        if (!next.isAfter(LocalDateTime.now())) next = next.plusDays(1)
        wakeUpAt(next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
    }

    suspend fun eveningCheck(replaceOwn: Boolean = false) {
        val result = planTomorrow(replaceOwn)
        Notifications.alarmPlan(context, result.title, result.text, offerReplace = result.keptOwn)
        schedulePlan(c.settings.current())
    }

    suspend fun planTomorrow(replaceOwn: Boolean): AutoAlarm = planning.withLock {
        _planningAlarm.value = true
        try {
            plan(replaceOwn)
        } finally {
            _planningAlarm.value = false
        }
    }

    private suspend fun plan(replaceOwn: Boolean): AutoAlarm {
        val settings = c.settings.current()
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now()
        val day = WakePlanner.targetDay(now)
        val clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        val morning = c.calendar.instances(day.atStartOfDay(zone).toInstant(), day.atTime(WakePlanner.MORNING_END).atZone(zone).toInstant())
            .filter { !it.allDay && !it.declined && it.calendarId !in settings.hiddenCalendars }
        val (alarmEvents, commitments) = morning.partition { WakeRules.isAlarm(it.title, it.calendarName) }
        val travel = c.db.eventMeta().allOnce().associate { it.eventId to it.travelMinutes }
        val activities = commitments.map {
            Activity(
                key = it.eventId.toString(), title = it.title,
                start = it.begin.atZone(zone).toLocalDateTime(), end = it.end.atZone(zone).toLocalDateTime(),
                location = it.location, travelMinutes = travel[it.eventId],
            )
        }
        val skip = skipped()
        val pending = alarmEvents.filter { it.begin.isAfter(Instant.now()) && "${it.eventId}@${it.begin.toEpochMilli()}" !in skip }
        val own = pending.filterNot(::isAuto).minByOrNull { it.begin }
        val ownAt = own?.begin?.atZone(zone)?.toLocalDateTime()
        if (ownAt != null && !replaceOwn) {
            val first = WakePlanner.firstCommitment(day, activities)
            val late = WakePlanner.latest(day, activities, settings.commute)?.let(ownAt::isAfter) == true
            return AutoAlarm(
                "Your ${ownAt.format(clock)} alarm stays",
                if (late && first != null) "It may be too late for ${first.title} at ${first.start.format(clock)}." else "You set it yourself, so I left it alone.",
                keptOwn = true,
            )
        }
        val rule = WakePlanner.rule(day, now, activities, settings.commute, settings.prepMinutes)
        val hermes = c.smart.hermesReady(settings)
        val advice = if (hermes) hermesWake(settings, day, rule) else null
        val advised = advice?.takeIf { WakePlanner.accepts(it.at, day, now, activities, settings.commute) }
        val chosen = advised ?: rule
        val note = when {
            advised != null -> " · Hermes"
            !hermes -> ""
            advice == null -> " · Hermes didn't answer, so I used your usual rule"
            else -> " · Hermes's time didn't fit, so I used your usual rule"
        }
        if (chosen == null) {
            if (ownAt != null) return AutoAlarm("Your ${ownAt.format(clock)} alarm stays", "Nothing is planned before noon, so there was nothing to work out.")
            pending.forEach { c.calendar.delete(it.eventId) }
            forgetAuto()
            refresh()
            return AutoAlarm("No alarm for ${day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())}", "Nothing before noon. Tap to set one yourself.")
        }
        val calendar = c.calendar.resolve("Alarms", emptyList(), settings.defaultCalendarId)
            ?: return AutoAlarm("Couldn't set an alarm", "There's no calendar remindr can write to.")
        pending.forEach {
            if (it.recurring || !it.writable) prefs.edit().putStringSet(KEY_SKIP, skipped() + "${it.eventId}@${it.begin.toEpochMilli()}").apply()
            else c.calendar.delete(it.eventId)
        }
        c.calendar.insert(
            NewEvent(
                calendarId = calendar, title = "⏰ Wake up", start = chosen.at, end = chosen.at.plusMinutes(10), allDay = false,
                description = chosen.reason + note + "\n\n" + AUTO_MARK, alertMinutes = null,
            ),
        )
        prefs.edit()
            .putLong(KEY_AUTO_AT, chosen.at.atZone(zone).toInstant().toEpochMilli())
            .putString(KEY_AUTO_NOTE, chosen.reason + note)
            .apply()
        refresh()
        val was = ownAt?.takeIf { it != chosen.at }?.let { " (was ${it.format(clock)})" }.orEmpty()
        return AutoAlarm("Alarm set for ${chosen.at.format(clock)}$was", chosen.reason + note)
    }

    private fun forgetAuto() = prefs.edit().remove(KEY_AUTO_AT).remove(KEY_AUTO_NOTE).apply()

    private suspend fun hermesWake(settings: AppSettings, day: LocalDate, rule: WakePlan?): WakePlan? {
        val client = c.smart.hermes(settings).getOrNull() ?: return null
        val proposal = withTimeoutOrNull(WAKE_TIMEOUT_MS) {
            runCatching { client.wake(c.advisor.context("", days = 2), day, rule?.let { "${it.at.toLocalTime()} (${it.reason})" }) }.getOrNull()
        } ?: return null
        val at = proposal.start ?: return null
        return WakePlan(at, proposal.reason.ifBlank { rule?.reason ?: "Hermes picked it" })
    }

    data class StoredDigest(val digest: DayDigest, val at: Long) {
        fun fresh(now: Long = System.currentTimeMillis()): Boolean = now - at in 0..FRESH_MS
        fun today(): Boolean = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
    }

    private val fetching = Mutex()
    private val _digest = MutableStateFlow(storedDigest())
    val digest: StateFlow<StoredDigest?> = _digest
    private val _asking = MutableStateFlow(false)
    val asking: StateFlow<Boolean> = _asking

    private fun storedDigest(): StoredDigest? {
        val head = prefs.getString(KEY_DIGEST_HEAD, null) ?: return null
        val lines = prefs.getString(KEY_DIGEST_LINES, null).orEmpty().lines().filter { it.isNotBlank() }
        return StoredDigest(DayDigest(head, lines), prefs.getLong(KEY_DIGEST_AT, 0))
    }

    suspend fun fetchDigest(waking: Boolean = true): StoredDigest? = fetching.withLock {
        if (waking) _digest.value?.takeIf { System.currentTimeMillis() - it.at in 0..RECENT_MS }?.let { return it }
        val settings = c.settings.current()
        if (!c.smart.hermesReady(settings)) return null
        val client = c.smart.hermes(settings).getOrNull() ?: return null
        _asking.value = true
        try {
            val text = withTimeoutOrNull(DIGEST_TIMEOUT_MS) { runCatching { client.digest(c.advisor.context("", days = 1), waking) }.getOrNull() }
            val parsed = text?.let(DayDigest::parse) ?: return null
            val stored = StoredDigest(parsed, System.currentTimeMillis())
            prefs.edit()
                .putString(KEY_DIGEST_HEAD, parsed.head)
                .putString(KEY_DIGEST_LINES, parsed.body)
                .putLong(KEY_DIGEST_AT, stored.at)
                .apply()
            _digest.value = stored
            stored
        } finally {
            _asking.value = false
        }
    }

    fun freshDigest(): DayDigest? = _digest.value?.takeIf { it.fresh() }?.digest

    fun todaysDigest(): StoredDigest? = _digest.value?.takeIf { it.today() }

    suspend fun digestToLockScreen() {
        val d = fetchDigest()?.digest ?: freshDigest() ?: return
        Notifications.brief(context, d.head to d.body, public = true, silent = true)
    }

    data class NextAlarm(val eventId: Long, val at: Instant, val end: Instant, val title: String, val recurring: Boolean, val writable: Boolean, val note: String? = null)

    private fun skipped(): Set<String> = prefs.getStringSet(KEY_SKIP, emptySet()) ?: emptySet()

    suspend fun next(): NextAlarm? {
        if (!c.settings.current().wakeAlarms) return null
        val now = Instant.now()
        val skip = skipped()
        return c.calendar.instances(now, now.plus(LOOKAHEAD))
            .filter { !it.allDay && it.begin.isAfter(now) && WakeRules.isAlarm(it.title, it.calendarName) }
            .filter { "${it.eventId}@${it.begin.toEpochMilli()}" !in skip }
            .minByOrNull { it.begin }
            ?.let { NextAlarm(it.eventId, it.begin, it.end, it.title, it.recurring, it.writable, prefs.getString(KEY_AUTO_NOTE, null).takeIf { _ -> isAuto(it) }) }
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
        forgetAuto()
        clearSnooze()
        refresh()
    }

    suspend fun refresh() {
        val settings = c.settings.current()
        schedulePlan(settings)
        if (!settings.wakeAlarms) {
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
        set(next.at.toEpochMilli(), next.title, digest = c.smart.hermesReady(settings))
    }

    fun snooze(title: String, minutes: Long = SNOOZE_MINUTES) {
        val at = System.currentTimeMillis() + minutes * 60_000
        prefs.edit().putLong(KEY_SNOOZE, at).apply()
        set(at, title, digest = false)
    }

    fun clearSnooze() = prefs.edit().remove(KEY_SNOOZE).apply()

    private fun set(at: Long, title: String, digest: Boolean) {
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent()), fireIntent(title))
        val prep = at - PREP_LEAD_MS
        when {
            !digest || prep <= System.currentTimeMillis() -> alarms.cancel(prepIntent())
            Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prep, prepIntent())
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prep, prepIntent())
        }
    }

    private fun cancel() {
        alarms.cancel(fireIntent(""))
        alarms.cancel(prepIntent())
    }

    companion object {
        const val ACTION_RING = "remindr.WAKE_RING"
        const val ACTION_STOP = "remindr.WAKE_STOP"
        const val ACTION_SNOOZE = "remindr.WAKE_SNOOZE"
        const val ACTION_PLAN = "remindr.WAKE_PLAN"
        const val ACTION_PLAN_REPLACE = "remindr.WAKE_PLAN_REPLACE"
        const val AUTO_MARK = "Set automatically by remindr."
        const val EXTRA_TITLE = "title"
        const val SNOOZE_MINUTES = 9L
        val LOOKAHEAD: Duration = Duration.ofDays(14)
        private const val KEY_SNOOZE = "snooze_until"
        private const val KEY_SKIP = "skip"
        private const val KEY_AUTO_AT = "auto_event_at"
        private const val KEY_AUTO_NOTE = "auto_event_note"
        private const val WAKE_TIMEOUT_MS = 120_000L
        private const val KEY_DIGEST_HEAD = "digest_head"
        private const val KEY_DIGEST_LINES = "digest_lines"
        private const val KEY_DIGEST_AT = "digest_at"
        private const val PREP_LEAD_MS = 4 * 60_000L
        private const val DIGEST_TIMEOUT_MS = 170_000L
        private const val RECENT_MS = 30 * 60_000L
        private const val FRESH_MS = 3 * 60 * 60_000L
    }
}

class AlarmRingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var title: String = "Wake up"
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var focus: AudioFocusRequest? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = (application as io.github.cst1.remindr.RemindrApp).container
        when (intent?.action) {
            WakeAlarms.ACTION_STOP -> {
                c.wake.clearSnooze()
                stopRinging()
                c.scope.launch {
                    c.wake.refresh()
                    c.wake.digestToLockScreen()
                }
                return START_NOT_STICKY
            }
            WakeAlarms.ACTION_SNOOZE -> {
                c.wake.snooze(title)
                stopRinging()
                return START_NOT_STICKY
            }
        }
        if (ringing != null) return START_NOT_STICKY
        title = intent?.getStringExtra(WakeAlarms.EXTRA_TITLE)?.ifBlank { null } ?: "Wake up"
        ringing = title
        c.wake.clearSnooze()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        startRinging()
        c.scope.launch { c.wake.fetchDigest() }
        handler.postDelayed({
            stopRinging()
            c.scope.launch { c.wake.refresh() }
        }, MAX_RING_MS)
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService<NotificationManager>()!!
        OLD_CHANNELS.forEach(nm::deleteNotificationChannel)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Wake-up alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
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
            .setContentText("Time to get up")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(ContextCompat.getColor(this, R.color.brand))
            .setColorized(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setOngoing(true)
            .addAction(0, "Snooze ${WakeAlarms.SNOOZE_MINUTES} min", action(WakeAlarms.ACTION_SNOOZE, 931))
            .addAction(0, "Stop", action(WakeAlarms.ACTION_STOP, 932))
            .build()
    }

    private fun startRinging() {
        val audio = getSystemService<AudioManager>()!!
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(ALARM_AUDIO).build()
            .also(audio::requestAudioFocus)
        player = sounds().firstNotNullOfOrNull(::play)
        if (player == null) beep()
        vibrate()
    }

    private fun sounds(): List<Uri> = listOfNotNull(
        Settings.System.DEFAULT_ALARM_ALERT_URI,
        runCatching { RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM) }.getOrNull(),
        Settings.System.DEFAULT_RINGTONE_URI,
        Settings.System.DEFAULT_NOTIFICATION_URI,
    )

    private fun play(uri: Uri): MediaPlayer? {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(ALARM_AUDIO)
            p.setDataSource(this, uri)
            p.isLooping = true
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            p.prepare()
            p.start()
            p
        } catch (e: Exception) {
            p.release()
            null
        }
    }

    private fun beep() {
        val t = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull() ?: return
        tone = t
        val tick = object : Runnable {
            override fun run() {
                t.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 800)
                handler.postDelayed(this, 1_600)
            }
        }
        tick.run()
    }

    @Suppress("DEPRECATION")
    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) getSystemService<VibratorManager>()?.defaultVibrator else getSystemService<Vibrator>()

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val v = vibrator() ?: return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 1400), 0)
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        else v.vibrate(effect, ALARM_AUDIO)
    }

    private fun silence() {
        ringing = null
        handler.removeCallbacksAndMessages(null)
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        tone?.release()
        tone = null
        vibrator()?.cancel()
        focus?.let { getSystemService<AudioManager>()?.abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun stopRinging() {
        silence()
        sendBroadcast(Intent(AlarmActivity.ACTION_FINISH).setPackage(packageName))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        silence()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "alarm_ringing"
        val OLD_CHANNELS = listOf("wake", "wake_alarm", "wake_ring", "alarm_service")
        const val NOTIFICATION_ID = 20
        const val MAX_RING_MS = 10 * 60_000L
        val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        @Volatile
        var ringing: String? = null
            private set
    }
}

class WakeWorkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = (application as io.github.cst1.remindr.RemindrApp).container
        val replace = intent?.action == WakeAlarms.ACTION_PLAN_REPLACE
        val plan = replace || intent?.action == WakeAlarms.ACTION_PLAN
        getSystemService<NotificationManager>()!!
            .createNotificationChannel(NotificationChannel(CHANNEL, "Alarm preparation", NotificationManager.IMPORTANCE_MIN))
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (plan) "Setting tomorrow's alarm" else "Getting your morning brief")
            .setSilent(true)
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0,
        )
        c.scope.launch {
            if (plan) c.wake.eveningCheck(replaceOwn = replace) else c.wake.fetchDigest()
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) = stopSelf()

    companion object {
        const val CHANNEL = "digest_prep"
        const val NOTIFICATION_ID = 22
    }
}
