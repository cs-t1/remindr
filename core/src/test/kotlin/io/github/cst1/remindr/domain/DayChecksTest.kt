package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DayChecksTest {
    private val day = LocalDate.of(2026, 12, 1)
    private fun b(t: String, h1: Int, m1: Int, h2: Int, m2: Int, e: Energy? = null) = Block(t, day.atTime(h1, m1), day.atTime(h2, m2), e)

    @Test
    fun freeGapBetweenEvents() {
        val blocks = listOf(b("A", 9, 0, 10, 0), b("B", 12, 0, 13, 0))
        val g = DayChecks.freeGap(blocks, day.atTime(11, 0))!!
        assertEquals("B", g.next.title)
        assertEquals(60, g.minutesLeft(day.atTime(11, 0)))
        assertEquals(0.5f, g.elapsed(day.atTime(11, 0)), 0.01f)
        assertNull(DayChecks.freeGap(blocks, day.atTime(9, 30)))
    }

    @Test
    fun gapsListed() {
        val gaps = DayChecks.gaps(listOf(b("A", 9, 0, 10, 0), b("B", 10, 10, 11, 0), b("C", 12, 0, 13, 0)))
        assertEquals(1, gaps.size)
        assertEquals("C" to 60L, gaps[0].first.title to gaps[0].second)
    }

    @Test
    fun overloadFindsLunchMarathonAndDip() {
        val blocks = listOf(
            b("Standup", 9, 0, 9, 30),
            b("Planning", 9, 30, 11, 0),
            b("Review", 11, 5, 12, 45),
            b("Client", 12, 45, 14, 15),
            b("Deep work", 14, 30, 16, 0, Energy.HIGH),
            b("Dinner", 21, 0, 23, 0),
        )
        val w = DayChecks.overload(day, blocks, EnergyCurve.DEFAULT, Sleep(day.atTime(1, 30), day.atTime(7, 0)))
        assertTrue(w.any { it.contains("booked") })
        assertTrue(w.any { it.contains("lunch") })
        assertTrue(w.any { it.contains("back-to-back from 09:00") })
        assertTrue(w.any { it.contains("Late finish (23:00)") })
        assertTrue(w.any { it.contains("Deep work at 14:30") })
    }

    @Test
    fun lightDayHasNoWarnings() {
        assertTrue(DayChecks.overload(day, listOf(b("Gym", 18, 0, 19, 0)), EnergyCurve.DEFAULT, null).isEmpty())
    }
}
