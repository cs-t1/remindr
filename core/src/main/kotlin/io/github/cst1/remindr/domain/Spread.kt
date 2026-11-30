package io.github.cst1.remindr.domain

import java.time.Duration
import java.time.LocalDateTime

object Spreader {
    fun plan(
        totalMinutes: Int,
        need: Energy,
        curve: EnergyCurve,
        busy: List<EnergyModel.Busy>,
        from: LocalDateTime,
        until: LocalDateTime,
        sessionMinutes: Int = 50,
        maxPerDay: Int = 2,
    ): List<LocalDateTime> {
        val sessions = ((totalMinutes + sessionMinutes - 1) / sessionMinutes).coerceAtLeast(1)
        val days = (Duration.between(from.toLocalDate().atStartOfDay(), until).toDays() + 1).toInt().coerceAtLeast(1)
        val taken = busy.toMutableList()
        val perDay = HashMap<java.time.LocalDate, Int>()
        val out = mutableListOf<LocalDateTime>()
        var cursor = from
        repeat(sessions) {
            var slot: LocalDateTime? = null
            var probe = cursor
            while (slot == null && probe.isBefore(until)) {
                val s = EnergyModel.suggestSlot(need, sessionMinutes, curve, taken, probe, days = days) ?: break
                if (!s.plusMinutes(sessionMinutes.toLong()).isAfter(until) && (perDay[s.toLocalDate()] ?: 0) < maxPerDay) {
                    slot = s
                } else {
                    probe = s.toLocalDate().plusDays(1).atStartOfDay()
                    if (s.plusMinutes(sessionMinutes.toLong()).isAfter(until)) break
                }
            }
            val chosen = slot ?: return out
            out += chosen
            perDay[chosen.toLocalDate()] = (perDay[chosen.toLocalDate()] ?: 0) + 1
            taken += EnergyModel.Busy(chosen.minusMinutes(15), chosen.plusMinutes(sessionMinutes + 15L))
        }
        return out.sorted()
    }
}
