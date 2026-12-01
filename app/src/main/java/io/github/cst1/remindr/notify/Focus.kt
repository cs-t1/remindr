package io.github.cst1.remindr.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.MainActivity
import io.github.cst1.remindr.R
import io.github.cst1.remindr.data.db.FocusSessionEntity
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.FocusRecord
import io.github.cst1.remindr.domain.Reality
import java.time.Duration

class FocusController(private val context: Context, private val c: AppContainer) {
    private val alarms = context.getSystemService<AlarmManager>()!!

    suspend fun start(title: String, refKey: String?, minutes: Int, energy: Energy?) {
        c.db.focus().active()?.let { c.db.focus().update(it.copy(endedAt = System.currentTimeMillis())) }
        val s = FocusSessionEntity(refKey = refKey, title = title, plannedMinutes = minutes.coerceAtLeast(5), startedAt = System.currentTimeMillis(), energy = energy?.value)
        val id = c.db.focus().insert(s)
        show(s.copy(id = id))
        scheduleEnd(s.copy(id = id))
        c.refreshWidgets()
    }

    suspend fun extend(minutes: Int) {
        val s = c.db.focus().active() ?: return
        val updated = s.copy(plannedMinutes = s.plannedMinutes + minutes)
        c.db.focus().update(updated)
        show(updated)
        scheduleEnd(updated)
    }

    suspend fun finish(completed: Boolean) {
        val s = c.db.focus().active() ?: return
        c.db.focus().update(s.copy(endedAt = System.currentTimeMillis(), completed = completed))
        alarms.cancel(endIntent())
        NotificationManagerCompat.from(context).cancel(Notifications.FOCUS_ID)
        if (completed) s.refKey?.takeIf { it.startsWith("r") }?.drop(1)?.toLongOrNull()?.let { c.actions.completeReminder(it) }
        c.refreshWidgets()
    }

    suspend fun expireStale() {
        val s = c.db.focus().active() ?: return
        val plannedEnd = s.startedAt + s.plannedMinutes * 60_000L
        if (System.currentTimeMillis() - plannedEnd < Duration.ofHours(3).toMillis()) return
        c.db.focus().update(s.copy(endedAt = plannedEnd, completed = false))
        alarms.cancel(endIntent())
        NotificationManagerCompat.from(context).cancel(Notifications.FOCUS_ID)
    }

    suspend fun onEnd() {
        val s = c.db.focus().active() ?: return
        show(s, overrun = true)
    }

    suspend fun overrunFactor(): Double {
        val since = System.currentTimeMillis() - Duration.ofDays(60).toMillis()
        return Reality.overrun(c.db.focus().finishedSince(since).map { it.toRecord() })
    }

    private fun endIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, Scheduler.FOCUS_CODE,
        Intent(context, AlarmReceiver::class.java).setAction(Actions.FOCUS_END),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun scheduleEnd(s: FocusSessionEntity) {
        val at = s.startedAt + s.plannedMinutes * 60_000L
        if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, endIntent())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, endIntent())
    }

    private fun action(action: String, code: Int, minutes: Int = 0): PendingIntent = PendingIntent.getBroadcast(
        context, code,
        Intent(context, AlarmReceiver::class.java).setAction(action).putExtra(Actions.EXTRA_MINUTES, minutes),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun show(s: FocusSessionEntity, overrun: Boolean = false) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val now = System.currentTimeMillis()
        val end = s.startedAt + s.plannedMinutes * 60_000L
        val elapsed = (now - s.startedAt).coerceAtLeast(0)
        val progress = (elapsed * 1000 / (s.plannedMinutes * 60_000L)).toInt().coerceIn(0, 1000)
        val leftMin = ((end - now) / 60_000).coerceAtLeast(0)
        val open = PendingIntent.getActivity(
            context, 7, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_REQUEST, MainActivity.REQUEST_FOCUS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(context, if (overrun) Channels.TRANSITIONS else Channels.FOCUS)
            .ownGroup("focus")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (overrun) "Time's up: ${s.title}" else "Focus: ${s.title}")
            .setContentText(if (overrun) "Wrap up, or give it 10 more minutes" else "$leftMin min left")
            .setOngoing(true)
            .setOnlyAlertOnce(!overrun)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open)
            .setStyle(NotificationCompat.ProgressStyle().setStyledByProgress(true).setProgress(if (overrun) 1000 else progress))
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(if (overrun) "Over" else "${leftMin}m")
            .setWhen(end)
            .setUsesChronometer(true)
            .setChronometerCountDown(!overrun)
            .addAction(0, "Done", action(Actions.FOCUS_DONE, 910))
            .addAction(0, "+10 min", action(Actions.FOCUS_EXTEND, 911, 10))
            .addAction(0, "Stop", action(Actions.FOCUS_STOP, 912))
        runCatching { NotificationManagerCompat.from(context).notify(Notifications.FOCUS_ID, b.build()) }
    }
}

fun FocusSessionEntity.toRecord(): FocusRecord = FocusRecord(
    plannedMinutes = plannedMinutes,
    actualMinutes = (((endedAt ?: startedAt) - startedAt) / 60_000).toInt(),
    energy = Energy.ofOrNull(energy),
    completed = completed,
)
