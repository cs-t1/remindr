package io.github.cst1.remindr

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.cst1.remindr.advisor.Advisor
import io.github.cst1.remindr.ai.SmartService
import io.github.cst1.remindr.data.health.SleepRepository
import io.github.cst1.remindr.data.calendar.CalendarRepository
import io.github.cst1.remindr.data.calendar.NewEvent
import io.github.cst1.remindr.data.db.NoteEntity
import io.github.cst1.remindr.data.db.ReminderDao
import io.github.cst1.remindr.data.db.ReminderEntity
import io.github.cst1.remindr.data.db.RemindrDatabase
import io.github.cst1.remindr.data.settings.SecretStore
import io.github.cst1.remindr.data.settings.SettingsStore
import io.github.cst1.remindr.domain.CheckIn
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.EnergyCurve
import io.github.cst1.remindr.domain.EnergyModel
import io.github.cst1.remindr.domain.Repeat
import io.github.cst1.remindr.domain.parse.EntryKind
import io.github.cst1.remindr.domain.parse.ParsedEntry
import io.github.cst1.remindr.domain.parse.QuickParser
import io.github.cst1.remindr.notify.Channels
import io.github.cst1.remindr.notify.NextUpController
import io.github.cst1.remindr.notify.Scheduler
import io.github.cst1.remindr.notify.nextDue
import io.github.cst1.remindr.widget.AgendaWidget
import io.github.cst1.remindr.widget.WidgetPreviews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class RemindrApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Channels.create(this)
        container.scope.launch {
            container.rescheduleAll()
            WidgetPreviews.publish(this@RemindrApp)
        }
        container.scope.launch {
            container.calendar.changes().drop(1).debounce(1500).collect {
                container.nextUp.refresh()
                container.refreshWidgets()
            }
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as RemindrApp).container

class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = RemindrDatabase.build(context)
    val reminders: ReminderDao = db.reminders()
    val calendar = CalendarRepository(context)
    val settings = SettingsStore(context)
    val secrets = SecretStore(context)
    val smart = SmartService(secrets)
    val scheduler = Scheduler(context)
    val nextUp = NextUpController(context, this)
    val actions = EntryActions(this)
    val sleep = SleepRepository(context, db.sleep())
    val advisor = Advisor(this)

    suspend fun parser() = QuickParser(dayFirst = settings.current().dayFirstDates)

    suspend fun energyNow(): Triple<Energy, EnergyCurve, List<CheckIn>> {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val checkIns = db.checkIns().sinceOnce(now.minus(Duration.ofDays(60)).toEpochMilli())
            .map { CheckIn(Instant.ofEpochMilli(it.at), Energy.of(it.energy)) }
        val curve = EnergyModel.learnedCurve(settings.current().energyDefaults, checkIns, now, zone)
        return Triple(EnergyModel.current(curve, checkIns, now, zone), curve, checkIns)
    }

    suspend fun rescheduleAll() {
        reminders.upcoming(System.currentTimeMillis()).forEach(scheduler::scheduleReminder)
        scheduler.scheduleCheckIns(settings.current().checkInNudges)
        nextUp.refresh()
    }

    suspend fun refreshWidgets() {
        runCatching { AgendaWidget().updateAll(context) }
    }
}

class EntryActions(private val c: AppContainer) {
    private val zone get() = ZoneId.systemDefault()

    suspend fun create(entry: ParsedEntry, calendarId: Long?): String {
        val now = System.currentTimeMillis()
        val result = when (entry.kind) {
            EntryKind.EVENT -> {
                val start = entry.start
                val calId = calendarId ?: c.settings.current().defaultCalendarId
                    ?: c.calendar.calendars().firstOrNull { it.writable }?.id
                if (start == null || calId == null) return create(entry.copy(kind = EntryKind.REMINDER), null)
                c.calendar.insert(
                    NewEvent(
                        calendarId = calId,
                        title = entry.title,
                        start = start,
                        end = entry.end ?: start.plusHours(1),
                        allDay = entry.allDay,
                        location = entry.location,
                        repeat = entry.repeat,
                        energy = entry.energy,
                        alertMinutes = if (entry.allDay) null else 10,
                    ),
                )
                c.nextUp.refresh()
                "Event added"
            }
            EntryKind.REMINDER -> {
                val r = ReminderEntity(
                    title = entry.title,
                    dueAt = entry.start?.atZone(zone)?.toInstant()?.toEpochMilli(),
                    allDay = entry.allDay,
                    durationMinutes = entry.durationMinutes ?: 30,
                    energy = entry.energy?.value,
                    repeat = entry.repeat.name,
                    location = entry.location,
                    tags = entry.tags.joinToString(","),
                    createdAt = now,
                )
                val id = c.reminders.insert(r)
                c.scheduler.scheduleReminder(r.copy(id = id))
                "Reminder added"
            }
            EntryKind.NOTE -> {
                c.db.notes().insert(NoteEntity(title = entry.title, createdAt = now, updatedAt = now))
                "Note added"
            }
        }
        c.refreshWidgets()
        return result
    }

    suspend fun saveReminder(r: ReminderEntity): Long {
        val id = if (r.id == 0L) c.reminders.insert(r) else r.id.also { c.reminders.update(r) }
        c.scheduler.scheduleReminder(r.copy(id = id))
        c.refreshWidgets()
        return id
    }

    suspend fun completeReminder(id: Long) {
        val r = c.reminders.get(id) ?: return
        val repeat = runCatching { Repeat.valueOf(r.repeat) }.getOrDefault(Repeat.NONE)
        val nextDue = r.dueAt?.let { repeat.nextDue(it, zone) }
        val updated = if (nextDue != null) r.copy(dueAt = nextDue) else r.copy(done = true, doneAt = System.currentTimeMillis())
        c.reminders.update(updated)
        c.scheduler.scheduleReminder(updated)
        c.refreshWidgets()
    }

    suspend fun reopenReminder(id: Long) {
        val r = c.reminders.get(id) ?: return
        c.reminders.update(r.copy(done = false, doneAt = null))
        c.scheduler.scheduleReminder(r.copy(done = false))
        c.refreshWidgets()
    }

    suspend fun snoozeReminder(id: Long, minutes: Int) {
        val r = c.reminders.get(id) ?: return
        val updated = r.copy(dueAt = System.currentTimeMillis() + minutes * 60_000L, allDay = false)
        c.reminders.update(updated)
        c.scheduler.scheduleReminder(updated)
        c.refreshWidgets()
    }

    suspend fun deleteReminder(id: Long) {
        c.scheduler.cancelReminder(id)
        c.reminders.delete(id)
        c.refreshWidgets()
    }
}
