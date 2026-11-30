package io.github.cst1.remindr.domain

import java.time.LocalDateTime

data class Activity(
    val key: String,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val location: String?,
    val travelMinutes: Int? = null,
)

data class Transition(
    val at: LocalDateTime,
    val from: Activity?,
    val to: Activity,
    val leaveBy: LocalDateTime?,
    val travelMinutes: Int,
)

object TransitionPlanner {
    fun travelBetween(from: Activity?, to: Activity, commute: Commute): Int {
        to.travelMinutes?.let { return it }
        val dest = to.location?.trim()?.lowercase().orEmpty()
        if (dest.isEmpty() || dest == "online" || dest.startsWith("http") || dest.contains("meet.google") || dest.contains("zoom")) return 0
        val origin = from?.location?.trim()?.lowercase()
            ?: commute.home.trim().lowercase().takeIf { it.isNotEmpty() }
        return if (origin == dest) 0 else commute.defaultMinutes
    }

    fun next(
        activities: List<Activity>,
        now: LocalDateTime,
        leadMinutes: Int,
        commute: Commute,
    ): Transition? {
        val sorted = activities.filter { it.end.isAfter(it.start) }.sortedBy { it.start }
        for (to in sorted) {
            if (!to.start.isAfter(now)) continue
            val from = sorted.lastOrNull { it.key != to.key && !it.start.isAfter(now) && it.end.isAfter(to.start.minusHours(3)) && !it.start.isAfter(to.start) }
                ?: sorted.lastOrNull { it.key != to.key && it.end <= to.start && it.end.isAfter(to.start.minusHours(3)) }
            val travel = travelBetween(from, to, commute)
            val leaveBy = if (travel > 0) to.start.minusMinutes(travel.toLong()) else null
            val at = (leaveBy ?: to.start).minusMinutes(leadMinutes.toLong())
            if (at.isAfter(now.minusMinutes(1))) return Transition(at, from, to, leaveBy, travel)
        }
        return null
    }
}
