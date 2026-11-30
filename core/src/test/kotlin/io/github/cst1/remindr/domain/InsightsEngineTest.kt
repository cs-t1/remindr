package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

class InsightsEngineTest {
    @Test
    fun heatmapCategoriesAndTypicalDay() {
        val monday = LocalDate.of(2026, 11, 2)
        val items = (0 until 4).flatMap { w ->
            val d = monday.plusWeeks(w.toLong())
            listOf(
                TimedItem("Standup", d.atTime(9, 30), d.atTime(10, 0), "Meetings"),
                TimedItem("Deep work", d.atTime(10, 0), d.atTime(12, 0), "Work", Energy.HIGH),
                TimedItem("Gym", d.plusDays(2).atTime(18, 0), d.plusDays(2).atTime(19, 0), "Exercise"),
            )
        }
        val s = InsightsEngine.compute(items, listOf(LocalDateTime.of(2026, 11, 3, 16, 5)), monday, monday.plusWeeks(4))
        assertEquals(4.0, s.weeks, 1e-9)
        assertEquals(DayOfWeek.MONDAY, s.busiestDay)
        assertEquals(3.5, s.hoursPerWeek, 1e-9)
        assertEquals(13.75, s.typicalStart!!, 1e-9)
        assertEquals("Work", s.categories.first().category)
        assertEquals(1.0, s.categories.first { it.category == "Exercise" }.perWeek, 1e-9)
        assertEquals(2.0, s.heatmap[0][9], 1e-9)
        assertEquals(4.0, s.heatmap[0][10], 1e-9)
        assertEquals(1, s.completionByHour[16])
        assertEquals("standup", InsightsEngine.titleKey("  Standup #42 "))
    }
}
