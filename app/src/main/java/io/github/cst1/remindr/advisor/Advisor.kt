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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class Advisor(private val c: AppContainer) {
    private val zone get() = ZoneId.systemDefault()

    suspend fun context(userNote: String): PlanContext {
        val settings = c.settings.current()
        if (settings.healthConnectSleep) runCatching { c.sleep.importFromHealthConnect(3) }
        val now = Instant.now()
        val nowLocal = LocalDateTime.now()
        val events = c.calendar.instances(now.minus(Duration.ofHours(2)), now.plus(Duration.ofHours(40)))
            .filter { !it.allDay && it.calendarId !in settings.hiddenCalendars }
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
        val todos = c.reminders.openDueBefore(now.plus(Duration.ofDays(2)).toEpochMilli()).plus(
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
            ProposalKind.ADD_BLOCK, ProposalKind.BEDTIME -> {
                val calId = settings.defaultCalendarId ?: c.calendar.calendars().firstOrNull { it.writable }?.id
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
                        description = "Added by remindr's plan advisor: ${p.reason}",
                        alertMinutes = if (p.blockType == "commute" || p.kind == ProposalKind.BEDTIME) 0 else null,
                    ),
                )
                if (p.blockType == "commute") {
                    val nextEvent = ctx.events.filter { !it.start.isBefore(end) }.minByOrNull { it.start }
                    nextEvent?.let {
                        val meta = c.db.eventMeta().get(it.id) ?: EventMetaEntity(it.id)
                        c.db.eventMeta().upsert(meta.copy(travelMinutes = Duration.between(start, end).toMinutes().toInt()))
                    }
                    c.db.eventMeta().upsert(EventMetaEntity(id, travelMinutes = 0))
                }
            }
        }
        c.nextUp.refresh()
        c.refreshWidgets()
        return "Applied"
    }

    suspend fun stats(weeks: Long = 8, categorize: Boolean): ScheduleStats {
        val settings = c.settings.current()
        val today = LocalDate.now()
        val from = today.minusWeeks(weeks)
        val events = c.calendar.instances(from.atStartOfDay(zone).toInstant(), today.atStartOfDay(zone).toInstant())
            .filter { !it.allDay && it.calendarId !in settings.hiddenCalendars }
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
