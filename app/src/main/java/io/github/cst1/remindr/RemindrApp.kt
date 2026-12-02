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
import io.github.cst1.remindr.notify.CalendarWatch
import io.github.cst1.remindr.notify.Channels
import io.github.cst1.remindr.notify.NextUpController
import io.github.cst1.remindr.notify.Scheduler
import io.github.cst1.remindr.notify.nextDue
import io.github.cst1.remindr.widget.AgendaWidget
import io.github.cst1.remindr.widget.WidgetPreviews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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
        CalendarWatch.ensure(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as RemindrApp).container

class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = RemindrDatabase.build(context)
    val reminders: ReminderDao = db.reminders()
    val calendar = CalendarRepository(context)
    val tasks = io.github.cst1.remindr.data.tasks.TasksRepository(context)
    val planning by lazy { io.github.cst1.remindr.data.tasks.TaskPlanning(this) }
    val settings = SettingsStore(context)
    val secrets = SecretStore(context)
    val smart = SmartService(secrets)
    val scheduler = Scheduler(context)
    val nextUp = NextUpController(context, this)
    val actions = EntryActions(this)
    val sleep = SleepRepository(context, db.sleep())
    val advisor = Advisor(this)
    val focus = io.github.cst1.remindr.notify.FocusController(context, this)
    val wake = io.github.cst1.remindr.alarm.WakeAlarms(context, this)
    val routines = io.github.cst1.remindr.notify.RoutineController(context, this)

    suspend fun parser() = QuickParser(dayFirst = settings.current().dayFirstDates)

    suspend fun energyNow(): Triple<Energy, EnergyCurve, List<CheckIn>> {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val checkIns = db.checkIns().sinceOnce(now.minus(Duration.ofDays(60)).toEpochMilli())
            .map { CheckIn(Instant.ofEpochMilli(it.at), Energy.of(it.energy)) }
        val doses = db.intakes().since(now.minus(Duration.ofHours(24)).toEpochMilli()).mapNotNull { i ->
            runCatching { io.github.cst1.remindr.domain.Intake.valueOf(i.kind) }.getOrNull()?.let {
                io.github.cst1.remindr.domain.IntakeDose(it, Instant.ofEpochMilli(i.at).atZone(zone).toLocalDateTime(), i.count)
            }
        }
        val curve = io.github.cst1.remindr.domain.Intakes.adjust(
            EnergyModel.learnedCurve(settings.current().energyDefaults, checkIns, now, zone),
            doses,
            now.atZone(zone).toLocalDate(),
        )
        return Triple(EnergyModel.current(curve, checkIns, now, zone), curve, checkIns)
    }

    suspend fun rescheduleAll() {
        focus.expireStale()
        reminders.upcoming(System.currentTimeMillis()).forEach(scheduler::scheduleReminder)
        scheduler.scheduleCheckIns(settings.current().checkInNudges)
        scheduler.scheduleMorningBrief(settings.current().morningBrief)
        scheduler.scheduleAmnesty()
        wake.refresh()
        routines.restore()
        nextUp.refresh()
        scheduler.scheduleWidgetTick(AgendaWidget.placed(context))
        CalendarWatch.ensure(context)
        WidgetPreviews.publishIfStale(context)
    }

    suspend fun morningBrief(): Pair<String, String> {
        val zone = ZoneId.systemDefault()
        val today = java.time.LocalDate.now()
        val events = calendar.instances(today.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant())
            .filter { it.calendarId !in settings.current().hiddenCalendars }
        val timed = events.filter { !it.allDay }
        val due = reminders.openDueBefore(today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()).size
        val (energy, curve, _) = energyNow()
        val lastSleep = sleep.recent(1).firstOrNull()
        val warnings = io.github.cst1.remindr.domain.DayChecks.overload(
            today,
            timed.map { io.github.cst1.remindr.domain.Block(it.title, it.begin.atZone(zone).toLocalDateTime(), it.end.atZone(zone).toLocalDateTime(), it.energy) },
            curve,
            lastSleep,
        )
        val time = java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
        val title = when {
            events.isEmpty() && due == 0 -> "A free day"
            else -> listOfNotNull(
                "${events.size} event${if (events.size == 1) "" else "s"}".takeIf { events.isNotEmpty() },
                "$due to-do${if (due == 1) "" else "s"}".takeIf { due > 0 },
            ).joinToString(" · ")
        }
        val body = buildList {
            timed.firstOrNull()?.let { add("First: ${it.title} at ${it.begin.atZone(zone).format(time)}") }
            lastSleep?.let { add("Slept %.1f h · energy now %s".format(it.hours, energy.label.lowercase())) }
            warnings.forEach { add("Heads-up: $it") }
            add("Tap to plan your day")
        }.joinToString("\n")
        return title to body
    }

    suspend fun refreshWidgets() {
        runCatching { AgendaWidget.refresh(context) }
    }
}

class EntryActions(private val c: AppContainer) {
    private val zone get() = ZoneId.systemDefault()

    suspend fun create(entry: ParsedEntry, calendarId: Long?): String {
        val now = System.currentTimeMillis()
        val result = when (entry.kind) {
            EntryKind.EVENT -> {
                val start = entry.start
                val calId = calendarId ?: c.calendar.resolve(entry.calendar, entry.tags, c.settings.current().defaultCalendarId)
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

    suspend fun addSteps(parent: ReminderEntity, steps: List<io.github.cst1.remindr.ai.SmartService.Step>): List<Long> {
        val now = System.currentTimeMillis()
        val ids = steps.map { st ->
            c.reminders.insert(
                ReminderEntity(
                    title = st.title,
                    durationMinutes = st.minutes,
                    energy = (st.energy ?: Energy.ofOrNull(parent.energy))?.value,
                    tags = parent.tags,
                    createdAt = now,
                    parentId = parent.id,
                ),
            )
        }
        c.refreshWidgets()
        return ids
    }

    suspend fun scheduleFirstStep(stepId: Long) {
        val r = c.reminders.get(stepId) ?: return
        val zone = ZoneId.systemDefault()
        val (_, curve, _) = c.energyNow()
        val now = Instant.now()
        val busy = c.calendar.instances(now, now.plus(Duration.ofDays(2))).filter { !it.allDay }
            .map { io.github.cst1.remindr.domain.EnergyModel.Busy(it.begin.atZone(zone).toLocalDateTime(), it.end.atZone(zone).toLocalDateTime()) }
        val slot = io.github.cst1.remindr.domain.EnergyModel.suggestSlot(
            Energy.ofOrNull(r.energy) ?: Energy.LOW, r.durationMinutes, curve, busy, java.time.LocalDateTime.now().plusMinutes(10),
        ) ?: return
        saveReminder(r.copy(dueAt = slot.atZone(zone).toInstant().toEpochMilli(), allDay = false))
    }

    suspend fun spread(r: ReminderEntity, totalMinutes: Int): Int {
        val zone = ZoneId.systemDefault()
        val due = r.dueAt ?: return 0
        val until = Instant.ofEpochMilli(due).atZone(zone).toLocalDateTime().let { if (r.allDay) it.toLocalDate().atTime(18, 0) else it }
        val (_, curve, _) = c.energyNow()
        val now = Instant.now()
        val busy = c.calendar.instances(now, until.atZone(zone).toInstant()).filter { !it.allDay }
            .map { io.github.cst1.remindr.domain.EnergyModel.Busy(it.begin.atZone(zone).toLocalDateTime(), it.end.atZone(zone).toLocalDateTime()) }
        val padded = io.github.cst1.remindr.domain.Reality.padded(totalMinutes, c.focus.overrunFactor())
        val slots = io.github.cst1.remindr.domain.Spreader.plan(
            padded, Energy.ofOrNull(r.energy) ?: Energy.MEDIUM, curve, busy, java.time.LocalDateTime.now().plusMinutes(15), until,
        )
        val calId = c.calendar.resolve(null, r.tags.split(',').filter { it.isNotBlank() }, c.settings.current().defaultCalendarId) ?: return 0
        slots.forEachIndexed { i, start ->
            c.calendar.insert(
                NewEvent(
                    calendarId = calId,
                    title = "Work on: ${r.title} (${i + 1}/${slots.size})",
                    start = start,
                    end = start.plusMinutes(50),
                    allDay = false,
                    description = "Planned by remindr before the due date",
                    energy = Energy.ofOrNull(r.energy),
                    alertMinutes = 5,
                ),
            )
        }
        c.nextUp.refresh()
        c.refreshWidgets()
        return slots.size
    }

    suspend fun triageAction(id: Long, action: String) {
        val r = c.reminders.get(id) ?: return
        val zone = ZoneId.systemDefault()
        val at9 = { d: java.time.LocalDate -> d.atTime(9, 0).atZone(zone).toInstant().toEpochMilli() }
        when (action) {
            "drop" -> c.reminders.update(r.copy(done = true, doneAt = System.currentTimeMillis()))
            "tomorrow" -> saveReminder(r.copy(dueAt = at9(java.time.LocalDate.now().plusDays(1)), allDay = true))
            "next_week" -> saveReminder(r.copy(dueAt = at9(java.time.LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))), allDay = true))
            "someday" -> saveReminder(r.copy(dueAt = null, allDay = false))
        }
        c.scheduler.cancelReminder(id)
        c.reminders.get(id)?.let(c.scheduler::scheduleReminder)
        c.refreshWidgets()
    }

    suspend fun logIntake(kind: io.github.cst1.remindr.domain.Intake): String {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val existing = c.db.intakes().latestOfKind(kind.name, now - Duration.ofMinutes(io.github.cst1.remindr.domain.Intake.GROUP_MINUTES).toMillis())
        val row = existing?.copy(count = existing.count + 1) ?: io.github.cst1.remindr.data.db.IntakeEntity(at = now, kind = kind.name)
        val start = Instant.ofEpochMilli(row.at).atZone(zone).toLocalDateTime()
        val title = kind.title(row.count)
        var eventId = row.eventId
        if (eventId == null || !c.calendar.updateTitle(eventId, title)) {
            val calId = c.calendar.resolve(null, emptyList(), c.settings.current().intakeCalendarId)
            eventId = calId?.let {
                c.calendar.insert(NewEvent(calendarId = it, title = title, start = start, end = start.plusMinutes(5), allDay = false, alertMinutes = null))
            }
        }
        val saved = row.copy(eventId = eventId)
        if (saved.id == 0L) c.db.intakes().insert(saved) else c.db.intakes().update(saved)
        c.refreshWidgets()
        return title
    }

    suspend fun applyHermesTasks(tasks: List<io.github.cst1.remindr.ai.HermesClient.RemoteTask>): Pair<Int, Int> {
        val zone = ZoneId.systemDefault()
        val open = c.reminders.open().first()
        var added = 0
        var closed = 0
        tasks.forEach { t ->
            val tag = "hermes:${t.id}"
            val local = open.firstOrNull { tag in it.tags.split(',') }
                ?: open.firstOrNull { "hermes" in it.tags.split(',') && it.title.equals(t.title, true) }
            val due = t.due?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }?.atTime(9, 0)?.atZone(zone)?.toInstant()?.toEpochMilli()
            when {
                t.status == "done" -> local?.let { completeReminder(it.id); closed++ }
                local != null -> {
                    val tags = (local.tags.split(',').filter { it.isNotBlank() && it != "hermes" } + tag).distinct().joinToString(",")
                    c.reminders.update(local.copy(tags = tags, title = t.title, dueAt = local.dueAt ?: due, allDay = local.dueAt == null && due != null || local.allDay))
                }
                else -> {
                    saveReminder(ReminderEntity(title = t.title, dueAt = due, allDay = due != null, tags = tag, createdAt = System.currentTimeMillis()))
                    added++
                }
            }
        }
        c.refreshWidgets()
        return added to closed
    }

    suspend fun deleteReminder(id: Long) {
        c.scheduler.cancelReminder(id)
        c.reminders.delete(id)
        c.refreshWidgets()
    }
}
