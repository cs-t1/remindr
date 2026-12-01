package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class DayLoadTest {
    private fun block(hours: Double, energy: Energy? = null): Block {
        val start = LocalDateTime.of(2026, 12, 1, 9, 0)
        return Block("x", start, start.plusMinutes((hours * 60).toLong()), energy)
    }

    @Test
    fun weighsHoursByEnergy() {
        assertEquals(Load.FREE, DayLoad.level(emptyList()))
        assertEquals(Load.LIGHT, DayLoad.level(listOf(block(1.0))))
        assertEquals(Load.MODERATE, DayLoad.level(listOf(block(1.0, Energy.HIGH))))
        assertEquals(Load.MODERATE, DayLoad.level(listOf(block(2.0), block(1.0))))
        assertEquals(Load.HEAVY, DayLoad.level(listOf(block(2.5, Energy.HIGH))))
        assertEquals(Load.HEAVY, DayLoad.level(listOf(block(4.0))))
        assertEquals(Load.MODERATE, DayLoad.level(listOf(block(5.0, Energy.LOW))))
    }
}
