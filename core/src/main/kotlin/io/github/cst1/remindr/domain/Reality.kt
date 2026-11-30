package io.github.cst1.remindr.domain

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.ceil

data class FocusRecord(val plannedMinutes: Int, val actualMinutes: Int, val energy: Energy?, val completed: Boolean)

data class RealityStats(
    val sessions: Int,
    val overrun: Double,
    val byEnergy: Map<Energy, Double>,
    val completionRate: Double,
    val onTimeRate: Double?,
)

object Reality {
    private const val MIN_SAMPLES = 3

    fun overrun(records: List<FocusRecord>): Double {
        val ratios = records.filter { it.plannedMinutes > 0 && it.actualMinutes > 0 }
            .map { it.actualMinutes.toDouble() / it.plannedMinutes }
        if (ratios.size < MIN_SAMPLES) return 1.0
        return median(ratios).coerceIn(0.5, 3.0)
    }

    fun stats(records: List<FocusRecord>, dueAndDone: List<Pair<LocalDateTime, LocalDateTime>>): RealityStats = RealityStats(
        sessions = records.size,
        overrun = overrun(records),
        byEnergy = records.groupBy { it.energy }.mapNotNull { (e, rs) -> e?.let { it to overrun(rs) } }
            .filter { (_, v) -> v != 1.0 }.toMap(),
        completionRate = if (records.isEmpty()) 0.0 else records.count { it.completed }.toDouble() / records.size,
        onTimeRate = dueAndDone.takeIf { it.isNotEmpty() }?.let { pairs ->
            pairs.count { (due, done) -> !done.isAfter(due.plusMinutes(60)) }.toDouble() / pairs.size
        },
    )

    fun padded(minutes: Int, factor: Double): Int = (ceil(minutes * factor / 5.0) * 5).toInt().coerceAtLeast(5)

    private fun median(xs: List<Double>): Double {
        val s = xs.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}

enum class Intake(
    val emoji: String,
    val singular: String,
    val plural: String,
    val onsetMin: Long,
    val peakFromMin: Long,
    val peakToMin: Long,
    val offMin: Long,
    val boost: Double,
    val crash: Double,
) {
    COFFEE("☕", "coffee", "coffees", 15, 30, 150, 300, 0.4, -0.2),
    IR("⚡", "IR pill", "IR pills", 30, 60, 240, 330, 0.8, -0.3),
    XR("⏳", "XR pill", "XR pills", 60, 120, 540, 720, 0.7, -0.2),
    ;

    fun effectAt(taken: LocalDateTime, at: LocalDateTime): Double {
        val m = Duration.between(taken, at).toMinutes()
        return when {
            m < onsetMin -> 0.0
            m < peakFromMin -> boost * (m - onsetMin).toDouble() / (peakFromMin - onsetMin)
            m <= peakToMin -> boost
            m <= offMin -> boost * (offMin - m).toDouble() / (offMin - peakToMin)
            m <= offMin + 60 -> crash
            else -> 0.0
        }
    }

    fun title(count: Int): String = "$count ${if (count == 1) singular else plural}"

    companion object {
        const val GROUP_MINUTES = 15L
    }
}

data class IntakeDose(val kind: Intake, val at: LocalDateTime, val count: Int = 1)

object Intakes {
    fun adjust(curve: EnergyCurve, doses: List<IntakeDose>, day: LocalDate): EnergyCurve {
        if (doses.isEmpty()) return curve
        return EnergyCurve(
            (0 until 24).map { h ->
                val at = day.atTime(h, 30)
                val lift = doses.sumOf { d -> d.kind.effectAt(d.at, at) * Math.pow(d.count.toDouble(), 0.7) }
                (curve.at(h) + lift).coerceIn(1.0, 3.0)
            },
        )
    }
}
