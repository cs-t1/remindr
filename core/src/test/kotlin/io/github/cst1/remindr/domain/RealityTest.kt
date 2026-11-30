package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RealityTest {
    @Test
    fun overrunNeedsSamplesAndUsesMedian() {
        assertEquals(1.0, Reality.overrun(listOf(FocusRecord(30, 60, null, true))), 1e-9)
        val rs = listOf(30 to 45, 60 to 90, 20 to 30, 10 to 100)
            .map { (p, a) -> FocusRecord(p, a, Energy.HIGH, true) }
        assertEquals(1.5, Reality.overrun(rs), 1e-9)
        assertEquals(45, Reality.padded(30, 1.5))
        assertEquals(35, Reality.padded(30, 1.1))
    }

    @Test
    fun statsCountOnTimeCompletion() {
        val due = LocalDateTime.of(2026, 12, 1, 10, 0)
        val s = Reality.stats(
            listOf(FocusRecord(30, 30, null, true), FocusRecord(30, 10, null, false)),
            listOf(due to due.plusMinutes(30), due to due.plusHours(5)),
        )
        assertEquals(0.5, s.completionRate, 1e-9)
        assertEquals(0.5, s.onTimeRate!!, 1e-9)
    }

    @Test
    fun medsLiftTheCurveThenCrash() {
        val day = LocalDate.of(2026, 12, 1)
        val adjusted = Intakes.adjust(EnergyCurve.DEFAULT, listOf(IntakeDose(Intake.IR, day.atTime(10, 0))), day)
        assertTrue(adjusted.at(13) > EnergyCurve.DEFAULT.at(13) + 0.5)
        assertTrue(adjusted.at(16) < EnergyCurve.DEFAULT.at(16))
        assertEquals(EnergyCurve.DEFAULT.at(7), adjusted.at(7), 1e-9)
        assertTrue(adjusted.hourly.all { it in 1.0..3.0 })
        val xr = Intakes.adjust(EnergyCurve.DEFAULT, listOf(IntakeDose(Intake.XR, day.atTime(8, 0))), day)
        assertTrue(xr.at(16) > EnergyCurve.DEFAULT.at(16))
    }

    @Test
    fun intakeTitles() {
        assertEquals("2 XR pills", Intake.XR.title(2))
        assertEquals("1 coffee", Intake.COFFEE.title(1))
        assertEquals("3 IR pills", Intake.IR.title(3))
    }
}
