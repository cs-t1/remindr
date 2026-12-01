package io.github.cst1.remindr.ui

import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.calendar.CalendarEvent
import io.github.cst1.remindr.data.db.ReminderEntity
import io.github.cst1.remindr.domain.Energy
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

sealed interface AgendaItem {
    val key: String
    val title: String
    val start: LocalDateTime?
    val allDay: Boolean
    val energy: Energy?

    data class Event(val event: CalendarEvent, val zone: ZoneId) : AgendaItem {
        override val key = "e${event.eventId}@${event.begin.toEpochMilli()}"
        override val title = event.title
        override val start: LocalDateTime = event.begin.atZone(zone).toLocalDateTime()
        val end: LocalDateTime = event.end.atZone(zone).toLocalDateTime()
        override val allDay = event.allDay
        override val energy = event.energy
        val meet: String? = event.meetLink
    }

    data class Reminder(val reminder: ReminderEntity, val zone: ZoneId) : AgendaItem {
        override val key = "r${reminder.id}"
        override val title = reminder.title
        override val start: LocalDateTime? = reminder.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
        override val allDay = reminder.allDay
        override val energy = Energy.ofOrNull(reminder.energy)
    }
}

data class AgendaDay(val date: LocalDate, val items: List<AgendaItem>) {
    val load: io.github.cst1.remindr.domain.Load = io.github.cst1.remindr.domain.DayLoad.level(
        items.mapNotNull { item ->
            when (item) {
                is AgendaItem.Event -> if (item.allDay || item.event.declined) null else io.github.cst1.remindr.domain.Block(item.title, item.start, item.end, item.energy)
                is AgendaItem.Reminder -> {
                    val start = item.start ?: return@mapNotNull null
                    io.github.cst1.remindr.domain.Block(item.title, start, start.plusMinutes(item.reminder.durationMinutes.toLong()), item.energy)
                }
            }
        },
    )
}

suspend fun AppContainer.loadAgenda(from: LocalDate, days: Int): List<AgendaDay> {
    val zone = ZoneId.systemDefault()
    val hidden = settings.current().hiddenCalendars
    val to = from.plusDays(days.toLong())
    val events = calendar.instances(from.atStartOfDay(zone).toInstant(), to.atStartOfDay(zone).toInstant())
        .filter { it.calendarId !in hidden }
        .map { AgendaItem.Event(it, zone) }
    val today = LocalDate.now()
    val reminders = reminders.openDueBefore(to.atStartOfDay(zone).toInstant().toEpochMilli())
        .map { AgendaItem.Reminder(it, zone) }
    val byDay = HashMap<LocalDate, MutableList<AgendaItem>>()
    events.forEach { e ->
        var d = e.start.toLocalDate()
        val last = if (e.allDay) e.end.toLocalDate().minusDays(1) else e.end.minusNanos(1).toLocalDate()
        while (!d.isAfter(last)) {
            if (!d.isBefore(from) && d.isBefore(to)) byDay.getOrPut(d) { mutableListOf() }.add(e)
            d = d.plusDays(1)
        }
    }
    reminders.forEach { r ->
        val d = r.start!!.toLocalDate().let { if (it.isBefore(today)) today else it }
        if (!d.isBefore(from) && d.isBefore(to)) byDay.getOrPut(d) { mutableListOf() }.add(r)
    }
    return (0 until days).map { i ->
        val d = from.plusDays(i.toLong())
        AgendaDay(d, byDay[d].orEmpty().sortedWith(compareBy({ !it.allDay }, { it.start?.toLocalTime() })))
    }
}
