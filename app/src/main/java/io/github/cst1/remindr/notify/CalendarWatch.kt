package io.github.cst1.remindr.notify

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.RemindrApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

class CalendarWatch : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val c = (application as RemindrApp).container
        work = c.scope.launch {
            runCatching { sync(this@CalendarWatch, c) }
            jobFinished(params, false)
            ensure(this@CalendarWatch, force = true)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 4_200
        private const val KEY_FINGERPRINT = "calendar_fingerprint"

        fun ensure(context: Context, force: Boolean = false) {
            val jobs = context.getSystemService<JobScheduler>() ?: return
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return
            if (!force && jobs.getPendingJob(JOB_ID) != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, CalendarWatch::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(5_000)
                .setTriggerContentMaxDelay(60_000)
                .build()
            runCatching { jobs.schedule(info) }
        }

        suspend fun sync(context: Context, c: AppContainer) {
            val now = Instant.now()
            val fingerprint = c.calendar.instances(now.minus(Duration.ofHours(12)), now.plus(Duration.ofDays(15)))
                .joinToString("\n") { "${it.eventId}|${it.begin}|${it.end}|${it.title}|${it.color}|${it.calendarId}|${it.location}|${it.energy?.name}" }
                .hashCode()
            val prefs = context.getSharedPreferences("live", Context.MODE_PRIVATE)
            if (prefs.contains(KEY_FINGERPRINT) && prefs.getInt(KEY_FINGERPRINT, 0) == fingerprint) return
            prefs.edit().putInt(KEY_FINGERPRINT, fingerprint).apply()
            c.nextUp.refresh()
            c.wake.refresh()
            c.refreshWidgets()
        }
    }
}
