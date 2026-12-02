package io.github.cst1.remindr.advisor

import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.calendar.NewEvent
import io.github.cst1.remindr.data.db.EventMetaEntity
import io.github.cst1.remindr.data.db.TitleCategoryEntity
import io.github.cst1.remindr.domain.DayAdvice
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.InsightsEngine
import io.github.cst1.remindr.domain.PlanContext
import io.github.cst1.remindr.domain.PlanEvent
import io.github.cst1.remindr.domain.PlanTodo
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import io.github.cst1.remindr.domain.ScheduleStats
import io.github.cst1.remindr.domain.TimedItem
import io.github.cst1.remindr.notify.toRecord
import io.github.cst1.remindr.ui.habits.habitProgress
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class Advisor(private val c: AppContainer) {
    private val zone get() = ZoneId.systemDefault()

    suspend fun context(userNote: String, days: Int = 2): PlanContext {
        val settings = c.settings.current()
        if (settings.healthConnectSleep) runCatching { c.sleep.importFromHealthConnect(3) }
        val now = Instant.now()
        val nowLocal = LocalDateTime.now()
        val horizon = maxOf(Duration.ofHours(40), Duration.ofDays(days.toLong()))
        val events = c.calendar.instances(now.minus(Duration.ofHours(2)), now.plus(horizon))
            .filter { !it.allDay && !it.declined && it.calendarId !in settings.hiddenCalendars }
            .map {
                PlanEvent(
                    id = it.eventId,
                    title = it.title,
                    start = it.begin.atZone(zone).toLocalDateTime(),
                    end = it.end.atZone(zone).toLocalDateTime(),
                    location = it.location,
                    energy = it.energy,
                    movable = it.movable,
                )
            }
        val todos = c.reminders.openDueBefore(now.plus(maxOf(Duration.ofDays(2), horizon)).toEpochMilli()).plus(
            c.db.reminders().openUndated(),
        ).distinctBy { it.id }.map {
            PlanTodo(
                id = it.id,
                title = it.title,
                energy = Energy.ofOrNull(it.energy),
                minutes = it.durationMinutes,
                due = it.dueAt?.let { d -> Instant.ofEpochMilli(d).atZone(zone).toLocalDateTime() },
            )
        }
        val (energy, curve, _) = c.energyNow()
        val sleep = c.sleep.recent(7)
        return PlanContext(
            now = nowLocal,
            events = events,
            todos = todos,
            currentEnergy = energy,
            curve = curve,
            lastSleep = sleep.firstOrNull()?.takeIf { Duration.between(it.end, nowLocal).toHours() < 20 },
            recentSleep = sleep,
            commute = settings.commute,
            userNote = userNote,
            calendars = c.calendar.writableNames(),
            overrun = c.focus.overrunFactor(),
            habits = c.habitProgress().map { "${it.habit.title}: ${it.done} done, ${it.planned} planned of ${it.habit.perWeek}, ${it.habit.minutes} min each" },
            warnings = io.github.cst1.remindr.domain.DayChecks.overload(
                nowLocal.toLocalDate(),
                events.map { io.github.cst1.remindr.domain.Block(it.title, it.start, it.end, it.energy) },
                curve,
                sleep.firstOrNull()?.takeIf { Duration.between(it.end, nowLocal).toHours() < 20 },
            ),
        )
    }

    suspend fun advise(userNote: String): Pair<PlanContext, DayAdvice?> {
        val ctx = context(userNote)
        return ctx to c.smart.advise(c.settings.current(), ctx)
    }

    suspend fun apply(p: Proposal, ctx: PlanContext): String {
        val settings = c.settings.current()
        when (p.kind) {
            ProposalKind.SCHEDULE_TODO -> {
                val r = c.reminders.get(p.refId ?: return "Missing to-do") ?: return "To-do is gone"
                c.actions.saveReminder(r.copy(dueAt = p.start!!.atZone(zone).toInstant().toEpochMilli(), allDay = false))
            }
            ProposalKind.MOVE_EVENT -> {
                val e = ctx.events.firstOrNull { it.id == p.refId } ?: return "Event is gone"
                val start = p.start ?: return "Missing time"
                val length = Duration.between(e.start, e.end)
                c.calendar.move(e.id, start, p.end?.takeIf { it.isAfter(start) } ?: start.plus(length))
            }
            ProposalKind.WAKE -> {
                val calId = c.calendar.resolve("Alarms", emptyList(), settings.defaultCalendarId) ?: return "No writable calendar"
                val start = p.start!!
                c.calendar.insert(
                    NewEvent(calendarId = calId, title = "⏰ Wake up", start = start, end = start.plusMinutes(10), allDay = false, description = p.reason, alertMinutes = null),
                )
                c.wake.refresh()
            }
            ProposalKind.ADD_BLOCK, ProposalKind.BEDTIME -> {
                val calId = c.calendar.resolve(p.calendar, emptyList(), settings.defaultCalendarId)
                    ?: return "No writable calendar"
                val start = p.start!!
                val end = p.end?.takeIf { it.isAfter(start) } ?: start.plusMinutes(15)
                val title = if (p.kind == ProposalKind.BEDTIME) p.title.ifBlank { "Bedtime" } else p.title
                val id = c.calendar.insert(
                    NewEvent(
                        calendarId = calId,
                        title = title,
                        start = start,
                        end = end,
                        allDay = false,
                        description = io.github.cst1.remindr.domain.FlexMarker.write("Added by remindr's plan advisor: ${p.reason}", p.flex),
                        alertMinutes = if (p.blockType == "commute" || p.kind == ProposalKind.BEDTIME) 0 else null,
                    ),
                )
                if (p.blockType == "commute") {
                    val nextEvent = ctx.events.filter { !it.start.isBefore(end) }.minByOrNull { it.start }
                    nextEvent?.let {
                        val meta = c.db.eventMeta().get(it.id) ?: EventMetaEntity(it.id)
                        c.db.eventMeta().upsert(meta.copy(travelMinutes = Duration.between(start, end).toMinutes().toInt()))
                        if (it.movable && !it.start.isAfter(end.plusMinutes(5))) {
                            val existing = c.calendar.group(it.id)?.takeIf { g -> !g.secondary }
                            val group = existing?.id ?: io.github.cst1.remindr.domain.GroupMarker.newId().also { g ->
                                c.calendar.setGroup(it.id, io.github.cst1.remindr.domain.GroupTag(g, secondary = false))
                            }
                            c.calendar.setGroup(id, io.github.cst1.remindr.domain.GroupTag(group, secondary = true))
                        }
                    }
                    c.db.eventMeta().upsert(EventMetaEntity(id, travelMinutes = 0))
                }
            }
        }
        c.nextUp.refresh()
        c.refreshWidgets()
        return "Applied"
    }

    suspend fun refreshTravel(
        onControl: (io.github.cst1.remindr.ai.RunControl?) -> Unit = {},
        onStatus: (String) -> Unit = {},
    ): Int {
        val settings = c.settings.current()
        val hermes = c.smart.hermes(settings).getOrNull() ?: return 0
        val now = Instant.now()
        val events = c.calendar.instances(now, now.plus(Duration.ofHours(36)))
            .filter { !it.allDay && it.calendarId !in settings.hiddenCalendars }
            .sortedBy { it.begin }
        val online = Regex("(meet\\.google|zoom|teams|http|online|visio)", RegexOption.IGNORE_CASE)
        var lastPlace: String? = settings.commute.home.ifBlank { null }
        var lastDay: java.time.LocalDate? = null
        val legs = mutableListOf<io.github.cst1.remindr.ai.HermesClient.Leg>()
        events.forEach { e ->
            val day = e.begin.atZone(zone).toLocalDate()
            if (day != lastDay) {
                lastPlace = settings.commute.home.ifBlank { null }
                lastDay = day
            }
            val place = e.location?.takeIf { it.isNotBlank() && !online.containsMatchIn(it) }
            if (place != null) {
                val from = lastPlace
                if (from != null && !from.equals(place, ignoreCase = true)) {
                    legs += io.github.cst1.remindr.ai.HermesClient.Leg(e.eventId, from, place, e.begin.atZone(zone).toLocalDateTime())
                }
                lastPlace = place
            }
        }
        val minutes = hermes.travelTimes(legs.distinctBy { it.id }, settings.commute.mode, onControl, onStatus)
        minutes.forEach { (id, m) ->
            val meta = c.db.eventMeta().get(id) ?: io.github.cst1.remindr.data.db.EventMetaEntity(id)
            c.db.eventMeta().upsert(meta.copy(travelMinutes = m))
        }
        if (minutes.isNotEmpty()) c.nextUp.refresh()
        return minutes.size
    }

    suspend fun reality(): io.github.cst1.remindr.domain.RealityStats {
        val since = Instant.now().minus(Duration.ofDays(60)).toEpochMilli()
        val records = c.db.focus().finishedSince(since).map { it.toRecord() }
        val pairs = c.reminders.doneSince(since).mapNotNull { r ->
            val due = r.dueAt ?: return@mapNotNull null
            val done = r.doneAt ?: return@mapNotNull null
            if (r.allDay) null else Instant.ofEpochMilli(due).atZone(zone).toLocalDateTime() to Instant.ofEpochMilli(done).atZone(zone).toLocalDateTime()
        }
        return io.github.cst1.remindr.domain.Reality.stats(records, pairs)
    }

    data class CalendarShare(val id: Long, val name: String, val color: Int, val hours: Double, val count: Int)

    private suspend fun pastEvents(weeks: Long, only: Set<Long>?): List<io.github.cst1.remindr.data.calendar.CalendarEvent> {
        val settings = c.settings.current()
        val today = LocalDate.now()
        val from = today.minusWeeks(weeks)
        return c.calendar.instances(from.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant())
            .filter { !it.allDay && it.end.isBefore(Instant.now()) && it.calendarId !in settings.hiddenCalendars }
            .filter { only.isNullOrEmpty() || it.calendarId in only }
    }

    suspend fun calendarShares(weeks: Long, only: Set<Long>?): List<CalendarShare> =
        pastEvents(weeks, only).groupBy { it.calendarId }.map { (id, evs) ->
            CalendarShare(id, evs.first().calendarName, evs.first().color, evs.sumOf { Duration.between(it.begin, it.end).toMinutes() } / 60.0, evs.size)
        }.sortedByDescending { it.hours }

    suspend fun stats(weeks: Long = 8, categorize: Boolean, only: Set<Long>? = null): ScheduleStats {
        val settings = c.settings.current()
        val today = LocalDate.now()
        val from = today.minusWeeks(weeks)
        val events = pastEvents(weeks, only)
        val cache = c.db.categories().all().associate { it.titleKey to it.category }.toMutableMap()
        if (categorize) {
            val missing = events.map { it.title }.distinctBy(InsightsEngine::titleKey)
                .filter { InsightsEngine.titleKey(it) !in cache }
            val labels = c.smart.categorize(settings, missing, cache.values.toSet())
            val rows = labels.map { (title, cat) -> TitleCategoryEntity(InsightsEngine.titleKey(title), cat) }
            c.db.categories().upsert(rows)
            rows.forEach { cache[it.titleKey] = it.category }
        }
        val items = events.map {
            TimedItem(
                title = it.title,
                start = it.begin.atZone(zone).toLocalDateTime(),
                end = it.end.atZone(zone).toLocalDateTime(),
                category = cache[InsightsEngine.titleKey(it.title)],
                energy = it.energy,
            )
        }
        val completions = c.reminders.doneSince(from.atStartOfDay(zone).toInstant().toEpochMilli())
            .mapNotNull { r -> r.doneAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() } }
        return InsightsEngine.compute(items, completions, from, today)
    }
}
