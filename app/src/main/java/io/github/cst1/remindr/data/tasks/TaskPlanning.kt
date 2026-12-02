package io.github.cst1.remindr.data.tasks

import android.provider.CalendarContract
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.calendar.CalendarEvent
import io.github.cst1.remindr.data.calendar.NewEvent
import io.github.cst1.remindr.domain.FlexRules
import io.github.cst1.remindr.domain.Span
import io.github.cst1.remindr.domain.TaskMarker
import io.github.cst1.remindr.domain.TaskPlanner
import io.github.cst1.remindr.domain.TaskSpec
import io.github.cst1.remindr.domain.TaskTag
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class TaskPlanning(private val c: AppContainer) {
    data class Outcome(val text: String, val undo: (suspend () -> Unit)?)

    private val zone get() = ZoneId.systemDefault()
    private fun local(i: Instant) = i.atZone(zone).toLocalDateTime()

    private suspend fun upcoming(): List<CalendarEvent> {
        val now = Instant.now()
        return c.calendar.instances(now.minusSeconds(3_600), now.plusSeconds(15L * 86_400))
    }

    suspend fun planned(): Map<String, CalendarEvent> {
        val now = Instant.now()
        return upcoming().filter { it.end.isAfter(now) }.mapNotNull { e -> TaskMarker.read(e.description)?.let { it.uid to e } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.minBy { it.begin } }
    }

    private suspend fun calendarId(): Long? = c.calendar.resolve(null, emptyList(), c.settings.current().defaultCalendarId)

    suspend fun timebox(t: TaskItem, start: LocalDateTime): Outcome? {
        val uid = t.uid ?: return Outcome("This task app doesn't give tasks an id remindr can link to", null)
        val cal = calendarId() ?: return Outcome("No calendar you can write to", null)
        val id = c.calendar.insert(
            NewEvent(cal, t.title, start, start.plusMinutes((t.length ?: 30).toLong()), allDay = false, description = TaskMarker.write(null, TaskTag(uid, auto = false)), alertMinutes = 5),
        )
        return Outcome("${t.title} planned for ${start.format(io.github.cst1.remindr.ui.common.timeFormat)}") { c.calendar.delete(id) }
    }

    suspend fun clear(t: TaskItem) {
        val uid = t.uid ?: return
        val now = Instant.now()
        upcoming().filter { it.begin.isAfter(now) && TaskMarker.read(it.description)?.uid == uid }.forEach { c.calendar.delete(it.eventId) }
    }

    suspend fun autoIfNeeded() {
        val prefs = c.context.getSharedPreferences("planning", android.content.Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        if (prefs.getString("day", null) == today) return
        prefs.edit().putString("day", today).apply()
        plan(quiet = true)
    }

    suspend fun plan(quiet: Boolean = false): Outcome? {
        val p = c.tasks.provider()?.takeIf { c.tasks.granted(it) } ?: return if (quiet) null else Outcome("Connect a task app first", null)
        val now = LocalDateTime.now()
        val day0 = now.toLocalDate().atStartOfDay()
        fun minute(t: LocalDateTime) = Duration.between(day0, t).toMinutes().toInt()
        fun at(m: Int) = day0.plusMinutes(m.toLong())
        val open = c.tasks.open(p).filter { it.uid != null && it.length != null }.distinctBy { it.uid }
        val openIds = open.map { it.uid!! }.toSet()
        val events = upcoming()
        val blocks = events.mapNotNull { e -> TaskMarker.read(e.description)?.let { e to it } }
        val replace = blocks.filter { (e, tag) -> local(e.begin).isAfter(now) && (tag.auto || tag.uid !in openIds) }
        val replaceIds = replace.map { it.first.eventId }.toSet()
        val held = blocks.filter { (e, _) -> e.eventId !in replaceIds && local(e.end).isAfter(now) }.map { it.second.uid }.toSet()
        val todo = open.filter { it.uid !in held }
        val busy = events.filter { e ->
            !e.allDay && e.selfStatus != CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED && !FlexRules.isBackground(e.description) &&
                local(e.end).isAfter(now) && e.eventId !in replaceIds && Duration.between(e.begin, e.end).toHours() < 24
        }.map { Span(minute(local(it.begin)), minute(local(it.end))) }
        val specs = todo.map { t ->
            TaskSpec(t.uid!!, t.length!!, t.due?.let { if (t.allDay) minute(it.toLocalDate().plusDays(1).atStartOfDay()) else minute(it) }, t.priority)
        }
        val plan = TaskPlanner.plan(specs, busy, minute(now) + 10, TaskPlanner.windows(14, 9 * 60, 20 * 60))
        val kept = mutableSetOf<Long>()
        val fresh = todo.mapNotNull { t ->
            val span = plan.placed[t.uid] ?: return@mapNotNull null
            val same = replace.firstOrNull { (e, tag) -> tag.uid == t.uid && minute(local(e.begin)) == span.start && minute(local(e.end)) == span.end }
            if (same != null) {
                kept += same.first.eventId
                null
            } else {
                t to span
            }
        }
        val dropped = replace.map { it.first }.filter { it.eventId !in kept }
        if (dropped.isEmpty() && fresh.isEmpty()) {
            return if (quiet) null else Outcome(if (open.isEmpty()) "Give a task a length to plan it" else "Your tasks are already planned", null)
        }
        val cal = calendarId() ?: return if (quiet) null else Outcome("No calendar you can write to", null)
        dropped.forEach { c.calendar.delete(it.eventId) }
        val made = fresh.map { (t, span) ->
            c.calendar.insert(NewEvent(cal, t.title, at(span.start), at(span.end), allDay = false, description = TaskMarker.write(null, TaskTag(t.uid!!, auto = true)), alertMinutes = 5))
        }
        val late = todo.filter { it.uid in plan.late }
        val text = (if (fresh.isEmpty()) "Cleared ${dropped.size} old slot${if (dropped.size == 1) "" else "s"}" else "Planned ${fresh.size} task${if (fresh.size == 1) "" else "s"}") +
            when (late.size) {
                0 -> ""
                1 -> " · ${late[0].title} doesn't fit before its due date"
                else -> " · ${late.size} don't fit before their due date"
            }
        return Outcome(text) {
            made.forEach { c.calendar.delete(it) }
            dropped.forEach { e ->
                c.calendar.insert(NewEvent(e.calendarId, e.title, local(e.begin), local(e.end), allDay = false, location = e.location, description = e.description, alertMinutes = 5))
            }
        }
    }
}
