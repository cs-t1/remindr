package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class EnergyModelTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDateTime.of(2026, 11, 30, 10, 0).toInstant(zone)

    @Test
    fun checkInsPullTheCurve() {
        val lowAt15 = (1..10).map { CheckIn(now.minusSeconds(86_400L * it).plusSeconds(5 * 3600), Energy.HIGH) }
        val learned = EnergyModel.learnedCurve(EnergyCurve.DEFAULT, lowAt15, now, zone)
        assertTrue(learned.at(15) > EnergyCurve.DEFAULT.at(15) + 0.8)
        assertEquals(EnergyCurve.DEFAULT.at(3), learned.at(3), 1e-9)
    }

    @Test
    fun freshCheckInWins() {
        val c = listOf(CheckIn(now.minusSeconds(600), Energy.LOW))
        assertEquals(Energy.LOW, EnergyModel.current(EnergyCurve.DEFAULT, c, now, zone))
        assertEquals(Energy.HIGH, EnergyModel.current(EnergyCurve.DEFAULT, emptyList(), now, zone))
    }

    @Test
    fun slotAvoidsBusyAndMatchesEnergy() {
        val from = LocalDateTime.of(2026, 11, 30, 8, 0)
        val busy = listOf(EnergyModel.Busy(from.withHour(10), from.withHour(12)))
        val slot = EnergyModel.suggestSlot(Energy.HIGH, 60, EnergyCurve.DEFAULT, busy, from)
        assertNotNull(slot)
        assertTrue(slot!!.hour !in 10..11)
        assertTrue(EnergyCurve.DEFAULT.at(slot.hour) >= 2.4)
        val low = EnergyModel.suggestSlot(Energy.LOW, 30, EnergyCurve.DEFAULT, emptyList(), from)!!
        assertTrue(EnergyCurve.DEFAULT.at(low.hour) <= 1.8)
    }

    @Test
    fun curveRoundTrips() {
        assertEquals(EnergyCurve.DEFAULT.hourly, EnergyCurve.parse(EnergyCurve.DEFAULT.serialize())!!.hourly)
    }
}
