package io.github.cst1.remindr.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import io.github.cst1.remindr.MainActivity
import io.github.cst1.remindr.R
import io.github.cst1.remindr.RemindrApp
import io.github.cst1.remindr.data.calendar.CalendarEvent
import io.github.cst1.remindr.data.db.CheckInEntity
import io.github.cst1.remindr.data.db.ReminderEntity
import io.github.cst1.remindr.domain.Activity
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.Transition
import io.github.cst1.remindr.domain.TransitionPlanner
import io.github.cst1.remindr.domain.Repeat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

object Channels {
    const val REMINDERS = "reminders"
    const val NEXT_UP = "next_up"
    const val CHECK_IN = "check_in"
    const val TRANSITIONS = "transitions"
    const val BRIEF = "brief"
    const val ALARM_PLAN = "alarm_plan"
    const val FOCUS = "focus"
    const val COMMUTE = "commute"

    fun create(context: Context) {
        val nm = context.getSystemService<NotificationManager>() ?: return
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Due reminders"
                },
                NotificationChannel(NEXT_UP, "Next up", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Live countdown to your next event"
                    setSound(null, null)
                },
                NotificationChannel(CHECK_IN, "Energy check-ins", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Quick nudges to log your energy"
                },
                NotificationChannel(FOCUS, "Focus", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Live progress of a focus session"
                    setSound(null, null)
                },
                NotificationChannel(COMMUTE, "Leave now", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Live countdown to when you need to leave"
                },
                NotificationChannel(BRIEF, "Morning brief", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Your day at a glance, with heads-ups"
                },
                NotificationChannel(ALARM_PLAN, "Tomorrow's alarm", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "What the evening check set your wake-up alarm to, and why"
                },
                NotificationChannel(TRANSITIONS, "Transitions", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Time to wrap up and move to the next activity"
                },
            ),
        )
    }
}

object Actions {
    const val REMINDER_FIRE = "remindr.REMINDER_FIRE"
    const val REMINDER_DONE = "remindr.REMINDER_DONE"
    const val REMINDER_SNOOZE = "remindr.REMINDER_SNOOZE"
    const val NEXT_UP = "remindr.NEXT_UP"
    const val TRANSITION = "remindr.TRANSITION"
    const val MORNING_BRIEF = "remindr.MORNING_BRIEF"
    const val AMNESTY = "remindr.AMNESTY"
    const val FOCUS_END = "remindr.FOCUS_END"
    const val FOCUS_DONE = "remindr.FOCUS_DONE"
    const val FOCUS_EXTEND = "remindr.FOCUS_EXTEND"
    const val FOCUS_STOP = "remindr.FOCUS_STOP"
    const val REMINDER_NAG = "remindr.REMINDER_NAG"
    const val ROUTINE_DONE = "remindr.ROUTINE_DONE"
    const val ROUTINE_SKIP = "remindr.ROUTINE_SKIP"
    const val ROUTINE_EXTEND = "remindr.ROUTINE_EXTEND"
    const val ROUTINE_STEP_END = "remindr.ROUTINE_STEP_END"
    const val EXTRA_COUNT = "count"
    const val CHECK_IN_NUDGE = "remindr.CHECK_IN_NUDGE"
    const val CHECK_IN_LOG = "remindr.CHECK_IN_LOG"
    const val WIDGET_TICK = "remindr.WIDGET_TICK"
    const val EXTRA_ID = "id"
    const val EXTRA_MINUTES = "minutes"
    const val EXTRA_ENERGY = "energy"
}

class Scheduler(private val context: Context) {
    private val alarms = context.getSystemService<AlarmManager>()!!
    private val zone get() = ZoneId.systemDefault()

    private fun pending(action: String, requestCode: Int, extras: Intent.() -> Unit = {}): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, AlarmReceiver::class.java).setAction(action).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun exact(at: Long, pi: PendingIntent) {
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun scheduleNag(id: Long, count: Int, everyMinutes: Int) {
        val pi = pending(Actions.REMINDER_NAG, NAG_CODE + id.toInt()) {
            putExtra(Actions.EXTRA_ID, id)
            putExtra(Actions.EXTRA_COUNT, count)
        }
        if (everyMinutes <= 0) {
            alarms.cancel(pi)
            return
        }
        var at = LocalDateTime.now().plusMinutes(everyMinutes.toLong())
        if (at.hour >= QUIET_FROM || at.hour < QUIET_UNTIL) {
            at = at.toLocalDate().let { if (at.hour >= QUIET_FROM) it.plusDays(1) else it }.atTime(QUIET_UNTIL, 0)
        }
        exact(at.atZone(zone).toInstant().toEpochMilli(), pi)
    }

    fun cancelNag(id: Long) = alarms.cancel(pending(Actions.REMINDER_NAG, NAG_CODE + id.toInt()) { putExtra(Actions.EXTRA_ID, id) })

    fun scheduleReminder(r: ReminderEntity) {
        val pi = pending(Actions.REMINDER_FIRE, r.id.toInt()) { putExtra(Actions.EXTRA_ID, r.id) }
        val due = r.dueAt
        if (r.done || due == null || due <= System.currentTimeMillis()) {
            alarms.cancel(pi)
            return
        }
        exact(if (r.allDay) Instant.ofEpochMilli(due).atZone(zone).toLocalDate().atTime(9, 0).atZone(zone).toInstant().toEpochMilli() else due, pi)
    }

    fun cancelReminder(id: Long) {
        alarms.cancel(pending(Actions.REMINDER_FIRE, id.toInt()) { putExtra(Actions.EXTRA_ID, id) })
    }

    fun scheduleLiveRefresh(at: Instant?) {
        val pi = pending(Actions.NEXT_UP, NEXT_UP_CODE)
        when {
            at == null -> alarms.cancel(pi)
            Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() -> alarms.setExact(AlarmManager.RTC, at.toEpochMilli(), pi)
            else -> alarms.setWindow(AlarmManager.RTC, at.toEpochMilli(), 60_000, pi)
        }
    }

    fun scheduleLiveAlert(at: Instant?) {
        val pi = pending(Actions.NEXT_UP, NEXT_UP_ALERT_CODE)
        if (at == null) alarms.cancel(pi) else exact(at.toEpochMilli(), pi)
    }

    fun scheduleWidgetTick(on: Boolean) {
        val pi = pending(Actions.WIDGET_TICK, WIDGET_CODE)
        if (!on) {
            alarms.cancel(pi)
            return
        }
        val every = AlarmManager.INTERVAL_HALF_HOUR
        alarms.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + every, every, pi)
    }

    fun scheduleTransition(at: Instant?) {
        val pi = pending(Actions.TRANSITION, TRANSITION_CODE)
        if (at == null) alarms.cancel(pi) else exact(at.toEpochMilli(), pi)
    }

    fun scheduleMorningBrief(enabled: Boolean) {
        val pi = pending(Actions.MORNING_BRIEF, MORNING_CODE)
        if (!enabled) {
            alarms.cancel(pi)
            return
        }
        var next = LocalDate.now().atTime(7, 30)
        if (!next.isAfter(LocalDateTime.now())) next = next.plusDays(1)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(zone).toInstant().toEpochMilli(), pi)
    }

    fun scheduleAmnesty() {
        var next = LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY)).atTime(18, 0)
        if (!next.isAfter(LocalDateTime.now())) next = next.plusWeeks(1)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(zone).toInstant().toEpochMilli(), pending(Actions.AMNESTY, AMNESTY_CODE))
    }

    fun scheduleCheckIns(enabled: Boolean) {
        CHECK_IN_HOURS.forEachIndexed { i, hour ->
            val pi = pending(Actions.CHECK_IN_NUDGE, CHECK_IN_CODE + i)
            if (!enabled) {
                alarms.cancel(pi)
                return@forEachIndexed
            }
            val now = LocalDateTime.now()
            var next = LocalDate.now().atTime(hour, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(zone).toInstant().toEpochMilli(), pi)
        }
    }

    companion object {
        const val NEXT_UP_CODE = 900_001
        const val CHECK_IN_CODE = 900_100
        const val TRANSITION_CODE = 900_002
        const val MORNING_CODE = 900_003
        const val FOCUS_CODE = 900_004
        const val AMNESTY_CODE = 900_005
        const val NEXT_UP_ALERT_CODE = 900_006
        const val WIDGET_CODE = 900_007
        const val ROUTINE_CODE = 900_008
        const val NAG_CODE = 950_000_000
        val CHECK_IN_HOURS = listOf(10, 14, 18)
        const val QUIET_FROM = 22
        const val QUIET_UNTIL = 8
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RemindrApp
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                handle(app, intent)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(app: RemindrApp, intent: Intent) {
        val c = app.container
        val id = intent.getLongExtra(Actions.EXTRA_ID, -1)
        when (intent.action) {
            Actions.REMINDER_FIRE -> c.reminders.get(id)?.takeIf { !it.done }?.let {
                Notifications.reminder(app, it)
                c.scheduler.scheduleNag(id, 1, c.settings.current().nagMinutes)
            }
            Actions.REMINDER_NAG -> {
                val r = c.reminders.get(id)
                val due = r?.dueAt
                if (r != null && !r.done && due != null && due <= System.currentTimeMillis()) {
                    val count = intent.getIntExtra(Actions.EXTRA_COUNT, 1)
                    NotificationManagerCompat.from(app).cancel(Notifications.reminderTag, id.toInt())
                    Notifications.reminder(app, r, count)
                    c.scheduler.scheduleNag(id, count + 1, c.settings.current().nagMinutes)
                }
            }
            Actions.ROUTINE_DONE -> c.routines.tick()
            Actions.ROUTINE_SKIP -> c.routines.skip()
            Actions.ROUTINE_EXTEND -> c.routines.extend(2)
            Actions.ROUTINE_STEP_END -> c.routines.onStepEnd()
            Actions.REMINDER_DONE -> {
                c.scheduler.cancelNag(id)
                c.actions.completeReminder(id)
                NotificationManagerCompat.from(app).cancel(Notifications.reminderTag, id.toInt())
            }
            Actions.REMINDER_SNOOZE -> {
                c.scheduler.cancelNag(id)
                c.actions.snoozeReminder(id, intent.getIntExtra(Actions.EXTRA_MINUTES, 15))
                NotificationManagerCompat.from(app).cancel(Notifications.reminderTag, id.toInt())
            }
            Actions.NEXT_UP -> c.nextUp.refresh()
            Actions.TRANSITION -> c.nextUp.refresh(fireTransition = true)
            Actions.AMNESTY -> {
                val stale = c.reminders.staleBefore(System.currentTimeMillis() - Duration.ofDays(io.github.cst1.remindr.ui.sheets.STALE_DAYS).toMillis())
                if (stale.isNotEmpty()) Notifications.amnesty(app, stale.size)
                c.scheduler.scheduleAmnesty()
                c.wake.refresh()
            }
            Actions.FOCUS_END -> c.focus.onEnd()
            Actions.FOCUS_DONE -> c.focus.finish(completed = true)
            Actions.FOCUS_STOP -> c.focus.finish(completed = false)
            Actions.FOCUS_EXTEND -> c.focus.extend(intent.getIntExtra(Actions.EXTRA_MINUTES, 10))
            Actions.MORNING_BRIEF -> {
                runCatching { c.advisor.refreshTravel() }
                val digest = c.wake.freshDigest()
                if (digest != null) Notifications.brief(app, digest.head to digest.body, public = true) else Notifications.brief(app, c.morningBrief())
                c.scheduler.scheduleMorningBrief(c.settings.current().morningBrief)
            }
            Actions.CHECK_IN_NUDGE -> {
                Notifications.checkIn(app)
                c.scheduler.scheduleCheckIns(c.settings.current().checkInNudges)
            }
            Actions.CHECK_IN_LOG -> {
                val energy = Energy.of(intent.getIntExtra(Actions.EXTRA_ENERGY, 2))
                c.db.checkIns().insert(CheckInEntity(at = System.currentTimeMillis(), energy = energy.value))
                NotificationManagerCompat.from(app).cancel(Notifications.CHECK_IN_ID)
                c.refreshWidgets()
            }
            Actions.WIDGET_TICK -> c.refreshWidgets()
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> c.rescheduleAll()
        }
    }
}

fun NotificationCompat.Builder.ownGroup(key: String): NotificationCompat.Builder = setGroup("remindr.$key")

object Notifications {
    const val reminderTag = "reminder"
    const val NEXT_UP_ID = 1
    const val CHECK_IN_ID = 2
    const val TRANSITION_ID = 3
    const val BRIEF_ID = 4
    const val FOCUS_ID = 5
    const val COMMUTE_ID = 6
    const val ALARM_PLAN_ID = 10
    const val ROUTINE_ID = 11
    const val ROUTINE_CUE_ID = 12

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(context: Context, action: String, code: Int, extras: Intent.() -> Unit): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, AlarmReceiver::class.java).setAction(action).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun canPost(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun reminder(context: Context, r: ReminderEntity, nagged: Int = 0) {
        if (!canPost(context)) return
        val code = r.id.toInt()
        val n = NotificationCompat.Builder(context, Channels.REMINDERS)
            .ownGroup("reminder.${r.id}")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(r.title)
            .setContentText(
                listOfNotNull(
                    if (nagged > 0) "Reminder ${nagged + 1}: still open" else null,
                    Energy.ofOrNull(r.energy)?.let { "${it.emoji} ${it.label} energy" },
                    r.location,
                ).joinToString(" · ").ifEmpty { "Reminder" },
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .addAction(0, "Done", action(context, Actions.REMINDER_DONE, code * 4) { putExtra(Actions.EXTRA_ID, r.id) })
            .addAction(0, "15 min", action(context, Actions.REMINDER_SNOOZE, code * 4 + 1) {
                putExtra(Actions.EXTRA_ID, r.id); putExtra(Actions.EXTRA_MINUTES, 15)
            })
            .addAction(0, "1 hour", action(context, Actions.REMINDER_SNOOZE, code * 4 + 2) {
                putExtra(Actions.EXTRA_ID, r.id); putExtra(Actions.EXTRA_MINUTES, 60)
            })
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(reminderTag, code, n) }
    }

    fun checkIn(context: Context) {
        if (!canPost(context)) return
        val b = NotificationCompat.Builder(context, Channels.CHECK_IN)
            .ownGroup("check-in")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("How's your energy?")
            .setContentText("One tap — it tunes your energy curve.")
            .setContentIntent(openApp(context))
            .setTimeoutAfter(Duration.ofHours(2).toMillis())
            .setAutoCancel(true)
        Energy.entries.forEach { e ->
            b.addAction(0, "${e.emoji} ${e.label}", action(context, Actions.CHECK_IN_LOG, 800 + e.value) {
                putExtra(Actions.EXTRA_ENERGY, e.value)
            })
        }
        runCatching { NotificationManagerCompat.from(context).notify(CHECK_IN_ID, b.build()) }
    }

    fun nextUp(context: Context, event: CalendarEvent, now: Instant) {
        if (!canPost(context)) return
        val zone = ZoneId.systemDefault()
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        val started = !now.isBefore(event.begin)
        val totalMs = Duration.between(event.begin, event.end).toMillis().coerceAtLeast(1)
        val progress = if (started) (Duration.between(event.begin, now).toMillis() * 1000 / totalMs).toInt().coerceIn(0, 1000) else 0
        val minutesUntil = Duration.between(now, event.begin).toMinutes().coerceAtLeast(0)
        val range = "${event.begin.atZone(zone).format(time)} – ${event.end.atZone(zone).format(time)}"

        val style = NotificationCompat.ProgressStyle()
            .setStyledByProgress(true)
            .setProgress(progress)
            .setProgressSegments(listOf(NotificationCompat.ProgressStyle.Segment(1000).setColor(event.color)))

        val b = NotificationCompat.Builder(context, Channels.NEXT_UP)
            .ownGroup("next-up")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (started) event.title else "${event.title} in $minutesUntil min")
            .setContentText(listOfNotNull(range, event.location).joinToString(" · "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setTimeoutAfter(Duration.between(now, event.end).toMillis().coerceAtLeast(1_000))
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setContentIntent(openApp(context))
            .setStyle(style)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(if (started) "Now" else "${minutesUntil}m")
            .setWhen(if (started) event.end.toEpochMilli() else event.begin.toEpochMilli())
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
        event.meetLink?.let { link ->
            val join = PendingIntent.getActivity(
                context, 6, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, "Join Meet", join)
        }
        runCatching { NotificationManagerCompat.from(context).notify(NEXT_UP_ID, b.build()) }
    }

    fun clearNextUp(context: Context) = NotificationManagerCompat.from(context).cancel(NEXT_UP_ID)

    fun commute(context: Context, t: Transition, now: java.time.LocalDateTime, alert: Boolean) {
        if (!canPost(context)) return
        val leaveBy = t.leaveBy ?: return
        val zone = ZoneId.systemDefault()
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        val waitStart = leaveBy.minusMinutes(NextUpController.COMMUTE_LEAD_MINUTES)
        val total = Duration.between(waitStart, t.to.start).toMinutes().coerceAtLeast(1)
        val done = Duration.between(waitStart, now).toMinutes().coerceIn(0, total)
        val waitShare = (NextUpController.COMMUTE_LEAD_MINUTES * 1000 / total).toInt()
        val leaving = !now.isBefore(leaveBy)
        val minsToLeave = Duration.between(now, leaveBy).toMinutes().coerceAtLeast(0)
        val style = NotificationCompat.ProgressStyle()
            .setStyledByProgress(true)
            .setProgress((done * 1000 / total).toInt())
            .setProgressSegments(
                listOf(
                    NotificationCompat.ProgressStyle.Segment(waitShare.coerceIn(1, 999)),
                    NotificationCompat.ProgressStyle.Segment((1000 - waitShare).coerceIn(1, 999)),
                ),
            )
        val n = NotificationCompat.Builder(context, Channels.COMMUTE)
            .ownGroup("commute")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (leaving) "Leave now for ${t.to.title}" else "Leave in $minsToLeave min for ${t.to.title}")
            .setContentText(listOfNotNull("${t.travelMinutes} min", t.to.location, "arrive ${t.to.start.format(time)}").joinToString(" · "))
            .setOngoing(true)
            .setOnlyAlertOnce(!alert)
            .setSilent(!alert)
            .setTimeoutAfter(Duration.between(now, t.to.start).toMillis().coerceAtLeast(1_000))
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setContentIntent(openApp(context))
            .setStyle(style)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(if (leaving) "Go" else "${minsToLeave}m")
            .setWhen((if (leaving) t.to.start else leaveBy).atZone(zone).toInstant().toEpochMilli())
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(COMMUTE_ID, n) }
    }

    fun clearCommute(context: Context) = NotificationManagerCompat.from(context).cancel(COMMUTE_ID)

    fun amnesty(context: Context, count: Int) {
        if (!canPost(context)) return
        val open = PendingIntent.getActivity(
            context, 8,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_REQUEST, MainActivity.REQUEST_AMNESTY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, Channels.BRIEF)
            .ownGroup("amnesty")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$count stale to-do${if (count == 1) "" else "s"}")
            .setContentText("Two minutes to sweep them and start the week lighter")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(9, n) }
    }

    fun brief(context: Context, brief: Pair<String, String>, public: Boolean = false, silent: Boolean = false) {
        if (!canPost(context)) return
        val open = PendingIntent.getActivity(
            context, 5,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "plan"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, Channels.BRIEF)
            .ownGroup("brief")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(brief.first)
            .setContentText(brief.second.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(brief.second))
            .setVisibility(if (public) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setSilent(silent)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(BRIEF_ID, n) }
    }

    fun alarmPlan(context: Context, title: String, text: String, offerReplace: Boolean = false) {
        if (!canPost(context)) return
        val open = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_REQUEST, MainActivity.REQUEST_ALARM),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, Channels.ALARM_PLAN)
            .ownGroup("alarm-plan")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply {
                if (offerReplace) {
                    val replace = PendingIntent.getForegroundService(
                        context, 11,
                        Intent(context, io.github.cst1.remindr.alarm.WakeWorkService::class.java).setAction(io.github.cst1.remindr.alarm.WakeAlarms.ACTION_PLAN_REPLACE),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    addAction(0, "Set it for me anyway", replace)
                }
            }
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ALARM_PLAN_ID, n) }
    }

    fun transition(context: Context, t: Transition) {
        if (!canPost(context)) return
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        val title = t.from?.let { "Wrap up ${it.title}" } ?: "Get ready"
        val text = buildString {
            append("Next: ${t.to.title} at ${t.to.start.format(time)}")
            t.leaveBy?.let { append(" · leave by ${it.format(time)} (${t.travelMinutes} min)") }
            t.to.location?.let { if (t.leaveBy != null) append("\n$it") }
        }
        val n = NotificationCompat.Builder(context, Channels.TRANSITIONS)
            .ownGroup("transition")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context))
            .setTimeoutAfter(Duration.ofMinutes(30).toMillis())
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TRANSITION_ID, n) }
    }
}

class NextUpController(
    private val context: Context,
    private val container: io.github.cst1.remindr.AppContainer,
) {
    private val prefs = context.getSharedPreferences("live", Context.MODE_PRIVATE)

    suspend fun refresh(fireTransition: Boolean = false) {
        val settings = container.settings.current()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val events = container.calendar.instances(now.minus(Duration.ofHours(12)), now.plus(Duration.ofDays(2)))
            .filter { !it.allDay && !it.declined && it.end.isAfter(now) && it.calendarId !in settings.hiddenCalendars }
        val quiet = mutableListOf<Instant>()
        val alerts = mutableListOf<Instant>()
        transitions(settings, events, now, zone, fireTransition, quiet, alerts)
        if (settings.nextUpLiveUpdates) {
            val current = events.firstOrNull { !it.begin.isAfter(now) }
            val next = events.firstOrNull { it.begin.isAfter(now) }
            val lead = Duration.ofMinutes(LEAD_MINUTES)
            val show = when {
                next != null && Duration.between(now, next.begin) <= lead -> next
                current != null -> current
                else -> null
            }
            if (show != null) {
                Notifications.nextUp(context, show, now)
                quiet += if (show.begin.isAfter(now)) show.begin else now.plus(Duration.ofMinutes(TICK_MINUTES))
                quiet += show.end
            } else {
                Notifications.clearNextUp(context)
            }
            next?.let { quiet += it.begin.minus(lead) }
        } else {
            Notifications.clearNextUp(context)
        }
        container.scheduler.scheduleLiveRefresh(quiet.filter { it.isAfter(now) }.minOrNull())
        container.scheduler.scheduleLiveAlert(alerts.filter { it.isAfter(now) }.minOrNull())
    }

    private suspend fun transitions(
        settings: io.github.cst1.remindr.data.settings.AppSettings,
        events: List<CalendarEvent>,
        now: Instant,
        zone: ZoneId,
        fire: Boolean,
        quiet: MutableList<Instant>,
        alerts: MutableList<Instant>,
    ) {
        if (!settings.transitionNudges) {
            container.scheduler.scheduleTransition(null)
            return
        }
        val travel = container.db.eventMeta().allOnce().associate { it.eventId to it.travelMinutes }
        val activities = events.map {
            Activity(
                key = "e${it.eventId}@${it.begin.toEpochMilli()}",
                title = it.title,
                start = it.begin.atZone(zone).toLocalDateTime(),
                end = it.end.atZone(zone).toLocalDateTime(),
                location = it.location,
                travelMinutes = travel[it.eventId],
            )
        } + container.reminders.upcoming(now.minus(Duration.ofHours(12)).toEpochMilli())
            .filter { !it.allDay && it.dueAt != null }
            .map {
                val start = Instant.ofEpochMilli(it.dueAt!!).atZone(zone).toLocalDateTime()
                Activity("r${it.id}", it.title, start, start.plusMinutes(it.durationMinutes.toLong()), it.location)
            }
        val nowLocal = now.atZone(zone).toLocalDateTime()
        if (fire) {
            TransitionPlanner.next(activities, nowLocal.minusMinutes(3), settings.transitionLeadMinutes, settings.commute)
                ?.takeIf { !it.at.isAfter(nowLocal.plusMinutes(1)) }
                ?.let { Notifications.transition(context, it) }
        }
        val upcoming = TransitionPlanner.next(activities, nowLocal.plusMinutes(1), settings.transitionLeadMinutes, settings.commute)
        container.scheduler.scheduleTransition(upcoming?.at?.atZone(zone)?.toInstant())

        val sorted = activities.sortedBy { it.start }
        val trip = sorted.filter { it.start.isAfter(nowLocal) && Duration.between(nowLocal, it.start).toHours() < 12 }
            .firstNotNullOfOrNull { to ->
                val from = sorted.lastOrNull { it.key != to.key && it.end <= to.start.plusMinutes(1) && !it.start.isAfter(to.start) }
                val travel = TransitionPlanner.travelBetween(from, to, settings.commute)
                if (travel > 0) to.start.minusMinutes(travel.toLong()).let { Transition(it, from, to, it, travel) } else null
            }
        val leaveBy = trip?.leaveBy
        if (trip == null || leaveBy == null) {
            Notifications.clearCommute(context)
            return
        }
        val showFrom = leaveBy.minusMinutes(COMMUTE_LEAD_MINUTES)
        if (!nowLocal.isBefore(showFrom) && nowLocal.isBefore(trip.to.start)) {
            val leaving = !nowLocal.isBefore(leaveBy)
            val alert = leaving && prefs.getString(KEY_LEAVE_ALERTED, null) != trip.to.key
            if (alert) prefs.edit().putString(KEY_LEAVE_ALERTED, trip.to.key).apply()
            Notifications.commute(context, trip, nowLocal, alert)
            quiet += now.plus(Duration.ofMinutes(TICK_MINUTES))
        } else {
            Notifications.clearCommute(context)
        }
        quiet += showFrom.atZone(zone).toInstant()
        quiet += trip.to.start.atZone(zone).toInstant()
        alerts += leaveBy.atZone(zone).toInstant()
    }

    companion object {
        const val LEAD_MINUTES = 15L
        const val COMMUTE_LEAD_MINUTES = 15L
        const val TICK_MINUTES = 5L
        private const val KEY_LEAVE_ALERTED = "leave_alerted"
    }
}

fun Repeat.nextDue(dueAt: Long, zone: ZoneId): Long? =
    next(Instant.ofEpochMilli(dueAt).atZone(zone).toLocalDateTime())?.atZone(zone)?.toInstant()?.toEpochMilli()
