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
import io.github.cst1.remindr.domain.Routine
import io.github.cst1.remindr.domain.RoutineRun
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class RoutineController(private val context: Context, private val c: AppContainer) {
    private val alarms = context.getSystemService<AlarmManager>()!!
    private val prefs = context.getSharedPreferences("routine", Context.MODE_PRIVATE)
    private val _run = MutableStateFlow(prefs.getString(KEY_RUN, null)?.let(RoutineRun::parse))
    val run: StateFlow<RoutineRun?> = _run
    private val _finished = MutableStateFlow<Finished?>(null)
    val finished: StateFlow<Finished?> = _finished

    data class Finished(val routine: Routine, val minutes: Long, val done: Int, val skipped: Int)

    fun start(routine: Routine) {
        _finished.value = null
        save(RoutineRun.start(routine, System.currentTimeMillis()))
    }

    fun toggle(i: Int) = update { it.toggle(i, System.currentTimeMillis()) }

    fun tick() = update { r -> r.current?.let { r.toggle(it, System.currentTimeMillis()) } ?: r }

    fun skip() = update { it.skip(System.currentTimeMillis()) }

    fun extend(minutes: Int) = update { it.extend(minutes) }

    fun stop() {
        _run.value = null
        prefs.edit().remove(KEY_RUN).apply()
        clear()
    }

    fun dismissFinished() {
        _finished.value = null
    }

    fun doneToday(routine: Routine): Long? =
        prefs.getLong(KEY_DONE + routine.name, 0).takeIf { it > 0 && Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now() }

    fun restore() {
        val r = _run.value ?: return
        if (System.currentTimeMillis() - r.startedAt > STALE_MS) stop() else show(r, cue = false)
    }

    fun onStepEnd() {
        val r = _run.value ?: return
        val end = r.stepEnd() ?: return
        if (System.currentTimeMillis() < end - 5_000) {
            schedule(r)
            return
        }
        cue(r)
    }

    private fun update(f: (RoutineRun) -> RoutineRun) {
        val r = _run.value ?: return
        val next = f(r)
        if (next.finished) finish(next) else save(next)
    }

    private fun save(r: RoutineRun) {
        _run.value = r
        prefs.edit().putString(KEY_RUN, r.serialize()).apply()
        show(r, cue = false)
    }

    private fun finish(r: RoutineRun) {
        val now = System.currentTimeMillis()
        prefs.edit().remove(KEY_RUN).putLong(KEY_DONE + r.routine.name, now).apply()
        _run.value = null
        _finished.value = Finished(r.routine, (now - r.startedAt) / RoutineRun.MINUTE, r.done.size, r.skipped.size)
        clear()
    }

    private fun clear() {
        alarms.cancel(stepIntent())
        NotificationManagerCompat.from(context).cancel(Notifications.ROUTINE_ID)
        NotificationManagerCompat.from(context).cancel(Notifications.ROUTINE_CUE_ID)
    }

    private fun stepIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, Scheduler.ROUTINE_CODE,
        Intent(context, AlarmReceiver::class.java).setAction(Actions.ROUTINE_STEP_END),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun schedule(r: RoutineRun) {
        val at = r.stepEnd() ?: return alarms.cancel(stepIntent())
        if (at <= System.currentTimeMillis()) return alarms.cancel(stepIntent())
        if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, stepIntent())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, stepIntent())
    }

    private fun action(action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        context, code, Intent(context, AlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun open(): PendingIntent = PendingIntent.getActivity(
        context, 12,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_REQUEST, MainActivity.REQUEST_ROUTINE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun show(r: RoutineRun, cue: Boolean) {
        NotificationManagerCompat.from(context).cancel(Notifications.ROUTINE_CUE_ID)
        schedule(r)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val i = r.current ?: return
        val step = r.routine.steps[i]
        val end = r.stepEnd()!!
        val now = System.currentTimeMillis()
        val over = now >= end
        val total = r.routine.minutes.coerceAtLeast(1)
        val segments = r.routine.steps.map { NotificationCompat.ProgressStyle.Segment((it.minutes * 1000 / total).coerceAtLeast(1)) }
        val doneMinutes = r.routine.steps.indices.filter { it in r.done || it in r.skipped }.sumOf { r.routine.steps[it].minutes }
        val stepShare = ((now - r.stepStartedAt).toDouble() / (end - r.stepStartedAt).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val progress = ((doneMinutes + step.minutes * stepShare) * 1000 / total).toInt().coerceIn(0, 1000)
        val next = r.routine.steps.indices.firstOrNull { it > i && it !in r.done && it !in r.skipped }?.let { r.routine.steps[it].title }
        val left = (r.routine.steps.size - r.done.size - r.skipped.size)
        val n = NotificationCompat.Builder(context, Channels.FOCUS)
            .ownGroup("routine")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (over) "Time's up: ${step.title}" else step.title)
            .setContentText(listOfNotNull("${r.routine.name} · $left left", next?.let { "next: $it" }).joinToString(" · "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open())
            .setStyle(NotificationCompat.ProgressStyle().setStyledByProgress(true).setProgressSegments(segments).setProgress(progress))
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(if (over) "Over" else "${((end - now) / RoutineRun.MINUTE + 1)}m")
            .setWhen(end)
            .setUsesChronometer(true)
            .setChronometerCountDown(!over)
            .addAction(0, "Done", action(Actions.ROUTINE_DONE, 913))
            .addAction(0, "Skip", action(Actions.ROUTINE_SKIP, 914))
            .addAction(0, "+2 min", action(Actions.ROUTINE_EXTEND, 915))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(Notifications.ROUTINE_ID, n) }
        if (cue) cue(r)
    }

    private fun cue(r: RoutineRun) {
        show(r, cue = false)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val i = r.current ?: return
        val next = r.routine.steps.indices.firstOrNull { it > i && it !in r.done && it !in r.skipped }?.let { r.routine.steps[it].title }
        val n = NotificationCompat.Builder(context, Channels.TRANSITIONS)
            .ownGroup("routine-cue")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Time's up: ${r.routine.steps[i].title}")
            .setContentText(next?.let { "Next: $it. Tap Done when you're there." } ?: "Last step. Tap Done to finish.")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open())
            .setAutoCancel(true)
            .setTimeoutAfter(3 * RoutineRun.MINUTE)
            .addAction(0, "Done", action(Actions.ROUTINE_DONE, 916))
            .addAction(0, "+2 min", action(Actions.ROUTINE_EXTEND, 917))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(Notifications.ROUTINE_CUE_ID, n) }
    }

    companion object {
        private const val KEY_RUN = "run"
        private const val KEY_DONE = "done_"
        private const val STALE_MS = 6 * 60 * RoutineRun.MINUTE
    }
}
