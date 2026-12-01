package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class GapSuggestionsTest {
    private val day = LocalDate.of(2026, 12, 1)
    private fun at(h: Int, m: Int = 0) = day.atTime(h, m)
    private val admin = QuickSchedule("Admin block", 15, flexible = true, maxMinutes = 60, energy = Energy.LOW)
    private val deep = QuickSchedule("Deep work", 90, flexible = true, maxMinutes = 180, energy = Energy.HIGH)
    private val walk = QuickSchedule("Walk outside", 20)
    private val busy = listOf(Block("Deep", at(9), at(11)), Block("Sync", at(11, 15), at(12)), Block("Lunch", at(12, 30), at(13, 30)), Block("Late", at(15), at(21)))

    @Test
    fun fillsGapsWithSchedulesThatFitInLengthAndEnergy() {
        val s = GapSuggestions.forDay(day, at(9, 2), busy, listOf(deep, admin, walk), EnergyCurve.DEFAULT)
        assertEquals(listOf("Walk outside", "Admin block"), s.map { it.schedule.name })
        assertEquals(at(12, 5), s[0].start)
        assertEquals(20, s[0].minutes)
        assertEquals(at(13, 35), s[1].start)
        assertEquals(60, s[1].minutes)
    }

    @Test
    fun doesNotOfferASessionAlreadyOnTheDay() {
        val s = GapSuggestions.forDay(day, at(9, 2), busy + Block("walk outside", at(8), at(8, 20)), listOf(walk, admin), EnergyCurve.DEFAULT)
        assertEquals(listOf("Admin block"), s.map { it.schedule.name })
    }

    @Test
    fun startsFromNowAndSkipsPastDays() {
        val s = GapSuggestions.forDay(day, at(13, 42), busy, listOf(walk), EnergyCurve.DEFAULT)
        assertEquals(at(13, 50), s.single().start)
        assertTrue(GapSuggestions.forDay(day.minusDays(1), at(9), busy, listOf(walk), EnergyCurve.DEFAULT).isEmpty())
    }

    @Test
    fun aFreeDayOffersTheFirstScheduleThatSuitsTheMorning() {
        val s = GapSuggestions.forDay(day.plusDays(1), LocalDateTime.of(2026, 12, 1, 20, 0), emptyList(), listOf(deep, admin), EnergyCurve.DEFAULT, max = 1)
        assertEquals("Deep work", s.single().schedule.name)
        assertEquals(day.plusDays(1).atTime(8, 5), s.single().start)
        assertEquals(180, s.single().minutes)
    }
}
