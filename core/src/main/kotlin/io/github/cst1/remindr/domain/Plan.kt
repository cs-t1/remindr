package io.github.cst1.remindr.domain

import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Sleep(val start: LocalDateTime, val end: LocalDateTime) {
    val hours: Double get() = Duration.between(start, end).toMinutes() / 60.0
}

data class Commute(
    val home: String = "",
    val work: String = "",
    val defaultMinutes: Int = 30,
    val mode: String = "transit",
)

data class PlanEvent(
    val id: Long,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val location: String?,
    val energy: Energy?,
    val movable: Boolean,
)

data class PlanTodo(
    val id: Long,
    val title: String,
    val energy: Energy?,
    val minutes: Int,
    val due: LocalDateTime?,
)

data class PlanContext(
    val now: LocalDateTime,
    val events: List<PlanEvent>,
    val todos: List<PlanTodo>,
    val currentEnergy: Energy,
    val curve: EnergyCurve,
    val lastSleep: Sleep?,
    val recentSleep: List<Sleep>,
    val commute: Commute,
    val userNote: String,
    val calendars: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val overrun: Double = 1.0,
    val habits: List<String> = emptyList(),
) {
    fun render(): String = buildString {
        val ts = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm", Locale.ROOT)
        val f = { d: Double -> "%.1f".format(Locale.ROOT, d) }
        appendLine("Now: ${now.format(ts)}")
        appendLine("Current energy: ${currentEnergy.label}")
        appendLine("Typical energy by hour (1 low .. 3 high), 0-23: ${curve.hourly.joinToString(",") { f(it) }}")
        if (lastSleep != null) {
            appendLine("Last sleep: ${lastSleep.start.format(ts)} to ${lastSleep.end.format(ts)} (${f(lastSleep.hours)} h)")
        } else {
            appendLine("Last sleep: unknown")
        }
        if (recentSleep.isNotEmpty()) {
            val avg = recentSleep.map { it.hours }.average()
            val bed = recentSleep.map { (it.start.hour + 24 - 12) % 24 + it.start.minute / 60.0 }.average()
            val typicalBed = (bed + 12) % 24
            appendLine("Previous ${recentSleep.size} nights: average ${f(avg)} h, typical bedtime ${ScheduleStats.clock(typicalBed)}")
            appendLine("Night before last: ${recentSleep.getOrNull(1)?.let { "${f(it.hours)} h, bed ${it.start.format(ts)}" } ?: "unknown"}")
        }
        if (calendars.isNotEmpty()) appendLine("Calendars you can write to: ${calendars.joinToString()}")
        if (habits.isNotEmpty()) appendLine("Habits this week: ${habits.joinToString("; ")}")
        if (overrun > 1.15) appendLine("Tasks usually take %.1fx the planned time: pad durations accordingly".format(Locale.ROOT, overrun))
        if (warnings.isNotEmpty()) appendLine("Heads-up for today: ${warnings.joinToString("; ")}")
        appendLine("Commute: home='${commute.home.ifBlank { "unknown" }}', work='${commute.work.ifBlank { "unknown" }}', usual ${commute.defaultMinutes} min by ${commute.mode}")
        appendLine("Events (id | start | end | title | location | energy | movable):")
        events.forEach {
            appendLine("- ${it.id} | ${it.start.format(ts)} | ${it.end.format(ts)} | ${it.title} | ${it.location ?: "-"} | ${it.energy?.label ?: "-"} | ${if (it.movable) "yes" else "no"}")
        }
        appendLine("Open to-dos (id | title | energy | minutes | due):")
        todos.forEach {
            appendLine("- ${it.id} | ${it.title} | ${it.energy?.label ?: "-"} | ${it.minutes} | ${it.due?.format(ts) ?: "-"}")
        }
        if (userNote.isNotBlank()) appendLine("What the user says about today: $userNote")
    }
}

enum class ProposalKind { SCHEDULE_TODO, MOVE_EVENT, ADD_BLOCK, BEDTIME, WAKE }

data class Proposal(
    val kind: ProposalKind,
    val refId: Long?,
    val title: String,
    val start: LocalDateTime?,
    val end: LocalDateTime?,
    val reason: String,
    val blockType: String? = null,
    val calendar: String? = null,
    val flex: Flex? = null,
)

data class DayAdvice(val summary: String, val proposals: List<Proposal>)

object PlanRules {
    fun sleepDebtHours(recent: List<Sleep>, target: Double = 7.5): Double =
        recent.take(3).sumOf { (target - it.hours).coerceAtLeast(0.0) }

    fun validate(advice: DayAdvice, ctx: PlanContext): DayAdvice {
        val events = ctx.events.associateBy { it.id }
        val todos = ctx.todos.associateBy { it.id }
        val kept = advice.proposals.filter { p ->
            when (p.kind) {
                ProposalKind.SCHEDULE_TODO -> p.refId in todos && p.start != null && p.start.isAfter(ctx.now.minusMinutes(5))
                ProposalKind.MOVE_EVENT -> events[p.refId]?.movable == true && p.start != null && p.start.isAfter(ctx.now)
                ProposalKind.ADD_BLOCK -> p.start != null && p.end != null && p.end.isAfter(p.start) && p.end.isAfter(ctx.now)
                ProposalKind.BEDTIME -> p.start != null
                ProposalKind.WAKE -> p.start != null && p.start.isAfter(ctx.now)
            }
        }
        return advice.copy(proposals = kept)
    }
}
