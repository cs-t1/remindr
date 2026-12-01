package io.github.cst1.remindr.domain

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

data class GapSuggestion(val schedule: QuickSchedule, val start: LocalDateTime, val end: LocalDateTime) {
    val minutes: Int get() = Duration.between(start, end).toMinutes().toInt()
}

object GapSuggestions {
    private const val BUFFER = 5L

    fun forDay(
        day: LocalDate,
        now: LocalDateTime,
        busy: List<Block>,
        schedules: List<QuickSchedule>,
        curve: EnergyCurve,
        dayStartHour: Int = 8,
        dayEndHour: Int = 21,
        max: Int = 3,
    ): List<GapSuggestion> {
        if (schedules.isEmpty() || day.isBefore(now.toLocalDate())) return emptyList()
        val rounded = now.withSecond(0).withNano(0).let { it.plusMinutes(((5 - it.minute % 5) % 5).toLong()) }
        var cursor = maxOf(day.atTime(dayStartHour, 0), if (day == now.toLocalDate()) rounded else day.atStartOfDay())
        val close = day.atTime(dayEndHour, 0)
        val free = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        busy.filter { it.end.isAfter(it.start) && it.end.isAfter(cursor) && it.start.isBefore(close) }.sortedBy { it.start }.forEach { b ->
            if (b.start.isAfter(cursor)) free += cursor to b.start
            if (b.end.isAfter(cursor)) cursor = b.end
        }
        if (cursor.isBefore(close)) free += cursor to close

        val left = schedules.filter { s -> busy.none { it.title.equals(s.name, ignoreCase = true) } }.toMutableList()
        val out = mutableListOf<GapSuggestion>()
        for ((from, to) in free) {
            if (out.size >= max || left.isEmpty()) break
            val room = Duration.between(from, to).toMinutes() - 2 * BUFFER
            val level = curve.levelAt(from.hour).value
            val pick = left.filter { it.minutes <= room }
                .map { it to (it.energy?.let { e -> abs(e.value - level) } ?: 0) }
                .filter { it.second <= 1 }
                .minByOrNull { it.second }
                ?.first ?: continue
            val length = if (pick.flexible) minOf(room, (pick.maxMinutes ?: maxOf(pick.minutes, 120)).toLong()) / 5 * 5 else pick.minutes.toLong()
            val start = from.plusMinutes(BUFFER)
            out += GapSuggestion(pick, start, start.plusMinutes(maxOf(length, pick.minutes.toLong())))
            left -= pick
        }
        return out
    }
}
