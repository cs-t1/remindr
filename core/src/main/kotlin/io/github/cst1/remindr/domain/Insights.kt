package io.github.cst1.remindr.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

data class TimedItem(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val category: String? = null,
    val energy: Energy? = null,
)

data class CategoryStat(val category: String, val count: Int, val hours: Double, val perWeek: Double)

data class ScheduleStats(
    val weeks: Double,
    val heatmap: Array<DoubleArray>,
    val hoursPerWeek: Double,
    val busiestDay: DayOfWeek?,
    val peakHour: Int?,
    val typicalStart: Double?,
    val typicalEnd: Double?,
    val categories: List<CategoryStat>,
    val loadByEnergy: Map<Energy, Double>,
    val remindersDonePerWeek: Double,
    val completionByHour: IntArray,
) {
    fun summaryForModel(): String = buildString {
        val f = { d: Double -> "%.1f".format(Locale.ROOT, d) }
        appendLine("Window: ${f(weeks)} weeks")
        appendLine("Scheduled hours per week: ${f(hoursPerWeek)}")
        busiestDay?.let { appendLine("Busiest weekday: $it") }
        peakHour?.let { appendLine("Most-booked hour: $it:00") }
        typicalStart?.let { appendLine("Typical first event starts: ${clock(it)}") }
        typicalEnd?.let { appendLine("Typical last event ends: ${clock(it)}") }
        appendLine("Hours by weekday (Mon..Sun): ${heatmap.joinToString { f(it.sum() / weeks.coerceAtLeast(1.0)) }}")
        appendLine("Categories (count, hours, per week):")
        categories.forEach { appendLine("- ${it.category}: ${it.count}, ${f(it.hours)}h, ${f(it.perWeek)}/wk") }
        appendLine("Scheduled hours by energy tag: ${loadByEnergy.entries.joinToString { "${it.key.label}=${f(it.value)}" }}")
        appendLine("Reminders completed per week: ${f(remindersDonePerWeek)}")
        appendLine("Reminder completions by hour (0-23): ${completionByHour.joinToString(",")}")
    }

    companion object {
        fun clock(h: Double): String = "%02d:%02d".format(Locale.ROOT, h.toInt(), ((h - h.toInt()) * 60).toInt())
    }
}

object InsightsEngine {
    fun compute(
        items: List<TimedItem>,
        completions: List<LocalDateTime>,
        from: LocalDate,
        to: LocalDate,
    ): ScheduleStats {
        val weeks = (ChronoUnit.DAYS.between(from, to).coerceAtLeast(1)) / 7.0
        val heat = Array(7) { DoubleArray(24) }
        val firstStarts = HashMap<LocalDate, Double>()
        val lastEnds = HashMap<LocalDate, Double>()
        val byCategory = HashMap<String, Pair<Int, Double>>()
        val byEnergy = HashMap<Energy, Double>()

        for (item in items) {
            if (!item.end.isAfter(item.start)) continue
            val hours = Duration.between(item.start, item.end).toMinutes() / 60.0
            if (hours > 16) continue
            var t = item.start
            while (t.isBefore(item.end)) {
                val next = minOf(t.truncatedTo(ChronoUnit.HOURS).plusHours(1), item.end)
                heat[t.dayOfWeek.value - 1][t.hour] += Duration.between(t, next).toMinutes() / 60.0
                t = next
            }
            val day = item.start.toLocalDate()
            val s = item.start.hour + item.start.minute / 60.0
            val e = item.end.hour + item.end.minute / 60.0 + if (item.end.toLocalDate() != day) 24 else 0
            firstStarts[day] = minOf(firstStarts[day] ?: s, s)
            lastEnds[day] = maxOf(lastEnds[day] ?: e, e)
            val cat = item.category ?: "Other"
            val (n, h) = byCategory[cat] ?: (0 to 0.0)
            byCategory[cat] = (n + 1) to (h + hours)
            item.energy?.let { byEnergy[it] = (byEnergy[it] ?: 0.0) + hours }
        }

        val total = heat.sumOf { it.sum() }
        val busiestDay = heat.indices.maxByOrNull { heat[it].sum() }?.takeIf { total > 0 }?.let { DayOfWeek.of(it + 1) }
        val peakHour = (0 until 24).maxByOrNull { h -> heat.sumOf { it[h] } }?.takeIf { total > 0 }
        val byHour = IntArray(24)
        completions.forEach { byHour[it.hour]++ }

        return ScheduleStats(
            weeks = weeks,
            heatmap = heat,
            hoursPerWeek = total / weeks,
            busiestDay = busiestDay,
            peakHour = peakHour,
            typicalStart = firstStarts.values.median(),
            typicalEnd = lastEnds.values.median(),
            categories = byCategory.map { (k, v) -> CategoryStat(k, v.first, v.second, v.first / weeks) }
                .sortedByDescending { it.hours },
            loadByEnergy = byEnergy,
            remindersDonePerWeek = completions.size / weeks,
            completionByHour = byHour,
        )
    }

    private fun Collection<Double>.median(): Double? {
        if (isEmpty()) return null
        val s = sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    fun titleKey(title: String): String =
        title.lowercase(Locale.ROOT).replace(Regex("[0-9#]+"), "").replace(Regex("\\s+"), " ").trim()
}
