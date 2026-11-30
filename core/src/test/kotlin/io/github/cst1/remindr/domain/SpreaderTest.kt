package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime

class SpreaderTest {
    @Test
    fun spreadsSessionsBeforeDeadlineWithoutOverlap() {
        val from = LocalDateTime.of(2026, 12, 1, 8, 0)
        val until = LocalDateTime.of(2026, 12, 4, 18, 0)
        val busy = listOf(EnergyModel.Busy(from.withHour(10), from.withHour(12)))
        val slots = Spreader.plan(240, Energy.HIGH, EnergyCurve.DEFAULT, busy, from, until)
        assertEquals(5, slots.size)
        assertTrue(slots.all { it.isBefore(until) && !it.isBefore(from) })
        assertTrue(slots.groupBy { it.toLocalDate() }.values.all { it.size <= 2 })
        assertTrue(slots.none { it.toLocalDate() == from.toLocalDate() && it.hour in 10..11 })
        slots.zipWithNext().forEach { (a, b) -> assertTrue(Duration.between(a, b).toMinutes() >= 50) }
    }

    @Test
    fun returnsWhatFitsWhenTimeRunsOut() {
        val from = LocalDateTime.of(2026, 12, 1, 20, 0)
        val slots = Spreader.plan(600, Energy.LOW, EnergyCurve.DEFAULT, emptyList(), from, from.plusHours(3))
        assertTrue(slots.size in 1..2)
    }
}
