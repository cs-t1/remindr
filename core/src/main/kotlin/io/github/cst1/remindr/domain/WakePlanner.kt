package io.github.cst1.remindr.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class WakePlan(val at: LocalDateTime, val reason: String)

object WakePlanner {
    val MORNING_END: LocalTime = LocalTime.NOON
    private val EARLIEST: LocalTime = LocalTime.of(3, 0)
    private val NIGHT_END: LocalTime = LocalTime.of(4, 0)
    private const val MARGIN_MINUTES = 10L
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private val routine = Regex(
        """routine|stretch|[ée]tirement|caf[ée]|coffee|breakfast|petit[- ]?d[ée]j|shower|douche|yoga|m[ée]ditat|journal|skincare|r[ée]veil|wake""",
        RegexOption.IGNORE_CASE,
    )

    fun isRoutine(first: Activity, commute: Commute): Boolean =
        TransitionPlanner.travelBetween(null, first, commute) == 0 && routine.containsMatchIn(first.title)

    fun targetDay(now: LocalDateTime): LocalDate =
        if (now.toLocalTime().isBefore(NIGHT_END)) now.toLocalDate() else now.toLocalDate().plusDays(1)

    fun firstCommitment(day: LocalDate, activities: List<Activity>): Activity? =
        activities.filter { it.start.toLocalDate() == day && it.start.toLocalTime().isBefore(MORNING_END) }.minByOrNull { it.start }

    fun latest(day: LocalDate, activities: List<Activity>, commute: Commute): LocalDateTime? {
        val first = firstCommitment(day, activities) ?: return null
        if (isRoutine(first, commute)) return first.start
        return first.start.minusMinutes(TransitionPlanner.travelBetween(null, first, commute) + MARGIN_MINUTES)
    }

    fun rule(day: LocalDate, now: LocalDateTime, activities: List<Activity>, commute: Commute, prepMinutes: Int): WakePlan? {
        val first = firstCommitment(day, activities) ?: return null
        if (isRoutine(first, commute)) {
            if (!first.start.isAfter(now.plusMinutes(MARGIN_MINUTES))) return null
            return WakePlan(first.start, "${first.title} at ${first.start.format(time)} starts your morning")
        }
        val travel = TransitionPlanner.travelBetween(null, first, commute)
        val at = first.start.minusMinutes((travel + prepMinutes).toLong())
        if (!at.isAfter(now.plusMinutes(MARGIN_MINUTES))) return null
        val parts = listOfNotNull(
            "${first.title} at ${first.start.format(time)}",
            "$travel min travel".takeIf { travel > 0 },
            "$prepMinutes min to get ready",
        )
        return WakePlan(at, parts.joinToString(", "))
    }

    fun accepts(candidate: LocalDateTime, day: LocalDate, now: LocalDateTime): Boolean {
        if (candidate.toLocalDate() != day || !candidate.isAfter(now.plusMinutes(MARGIN_MINUTES))) return false
        val t = candidate.toLocalTime()
        return !t.isBefore(EARLIEST) && !t.isAfter(MORNING_END)
    }
}
