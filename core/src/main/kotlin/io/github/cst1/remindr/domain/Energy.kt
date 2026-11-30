package io.github.cst1.remindr.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

enum class Energy(val value: Int, val label: String, val emoji: String) {
    LOW(1, "Low", "🪫"),
    MEDIUM(2, "Medium", "🔋"),
    HIGH(3, "High", "⚡");

    companion object {
        fun of(value: Int): Energy = entries.minBy { kotlin.math.abs(it.value - value) }
        fun ofOrNull(value: Int?): Energy? = value?.let(::of)
    }
}

data class CheckIn(val at: Instant, val energy: Energy)

data class EnergyCurve(val hourly: List<Double>) {
    init {
        require(hourly.size == 24)
    }

    fun at(hour: Int): Double = hourly[hour.mod(24)]
    fun levelAt(hour: Int): Energy = Energy.of(at(hour).roundToInt())

    fun serialize(): String = hourly.joinToString(",") { "%.2f".format(java.util.Locale.ROOT, it) }

    companion object {
        val DEFAULT = EnergyCurve(
            listOf(
                1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0,
                1.5, 2.0, 2.6, 3.0, 3.0, 2.4,
                1.8, 1.5, 1.7, 2.2, 2.5, 2.3,
                2.0, 1.7, 1.4, 1.2, 1.0,
            ),
        )

        fun parse(raw: String?): EnergyCurve? = raw
            ?.split(',')
            ?.mapNotNull { it.trim().toDoubleOrNull() }
            ?.takeIf { it.size == 24 }
            ?.let(::EnergyCurve)
    }
}

object EnergyModel {
    private const val HALF_LIFE_DAYS = 14.0
    private const val PRIOR_WEIGHT = 2.0
    private val FRESH_CHECK_IN = Duration.ofMinutes(90)

    fun learnedCurve(
        defaults: EnergyCurve,
        checkIns: List<CheckIn>,
        now: Instant,
        zone: ZoneId,
    ): EnergyCurve {
        val sums = DoubleArray(24)
        val weights = DoubleArray(24)
        for (c in checkIns) {
            val ageDays = Duration.between(c.at, now).toHours() / 24.0
            if (ageDays < 0) continue
            val w = Math.pow(0.5, ageDays / HALF_LIFE_DAYS)
            val hour = c.at.atZone(zone).hour
            for (offset in -1..1) {
                val h = (hour + offset).mod(24)
                val spread = if (offset == 0) 1.0 else 0.35
                sums[h] += c.energy.value * w * spread
                weights[h] += w * spread
            }
        }
        return EnergyCurve(
            (0 until 24).map { h ->
                (defaults.at(h) * PRIOR_WEIGHT + sums[h]) / (PRIOR_WEIGHT + weights[h])
            },
        )
    }

    fun current(curve: EnergyCurve, checkIns: List<CheckIn>, now: Instant, zone: ZoneId): Energy {
        val latest = checkIns.maxByOrNull { it.at }
        if (latest != null && Duration.between(latest.at, now) <= FRESH_CHECK_IN) return latest.energy
        return curve.levelAt(now.atZone(zone).hour)
    }

    data class Busy(val start: LocalDateTime, val end: LocalDateTime)

    fun suggestSlot(
        need: Energy,
        durationMinutes: Int,
        curve: EnergyCurve,
        busy: List<Busy>,
        from: LocalDateTime,
        days: Int = 3,
        dayStartHour: Int = 8,
        dayEndHour: Int = 22,
    ): LocalDateTime? {
        val minutes = durationMinutes.coerceAtLeast(15).toLong()
        var best: Pair<LocalDateTime, Double>? = null
        val firstDay: LocalDate = from.toLocalDate()
        for (d in 0 until days) {
            val day = firstDay.plusDays(d.toLong())
            for (h in dayStartHour until dayEndHour) {
                for (m in listOf(0, 30)) {
                    val start = day.atTime(h, m)
                    if (start.isBefore(from)) continue
                    val end = start.plusMinutes(minutes)
                    if (end.toLocalDate() != day || end.hour > dayEndHour) continue
                    if (busy.any { start < it.end && end > it.start }) continue
                    val fit = kotlin.math.abs(curve.at(h) - need.value)
                    val score = fit + d * 0.6 + Duration.between(from, start).toMinutes() / 6000.0
                    if (best == null || score < best.second) best = start to score
                }
            }
        }
        return best?.first
    }
}
