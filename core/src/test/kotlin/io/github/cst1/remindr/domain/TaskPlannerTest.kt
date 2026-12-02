package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPlannerTest {
    private fun h(hour: Int, minute: Int = 0) = hour * 60 + minute
    private val week = TaskPlanner.windows(7, h(9), h(20))

    @Test
    fun earliestDeadlineGoesFirstIntoTheFirstGapThatFits() {
        val busy = listOf(Span(h(9), h(10)), Span(h(10, 30), h(12)))
        val p = TaskPlanner.plan(
            listOf(TaskSpec("later", 60, deadline = Reflow.DAY * 3), TaskSpec("soon", 45, deadline = h(18))),
            busy, from = h(8, 50), windows = week,
        )
        assertEquals(Span(h(12), h(12, 45)), p.placed["soon"])
        assertEquals(Span(h(12, 45), h(13, 45)), p.placed["later"])
        assertTrue(p.late.isEmpty())
    }

    @Test
    fun aTaskThatCannotMakeItsDeadlineIsPlacedLaterAndFlagged() {
        val busy = listOf(Span(h(9), h(20)))
        val p = TaskPlanner.plan(listOf(TaskSpec("report", 60, deadline = h(20))), busy, from = h(9), windows = week)
        assertEquals(Span(Reflow.DAY + h(9), Reflow.DAY + h(10)), p.placed["report"])
        assertEquals(setOf("report"), p.late)
    }

    @Test
    fun startsAfterNowOnAQuarterHourAndStaysInsideTheDay() {
        val p = TaskPlanner.plan(listOf(TaskSpec("a", 90)), emptyList(), from = h(19, 7), windows = week)
        assertEquals(Span(Reflow.DAY + h(9), Reflow.DAY + h(10, 30)), p.placed["a"])
    }

    @Test
    fun markersRoundTrip() {
        val notes = TaskMarker.write("[flex: free]", TaskTag("ABC-123@nextcloud", auto = true))
        assertEquals(TaskTag("ABC-123@nextcloud", true), TaskMarker.read(notes))
        assertEquals("[flex: free]", TaskMarker.write(notes, null))
        assertEquals(90, LengthMarker.read(LengthMarker.write("buy milk", 90)))
        assertEquals("[length: 1h30]\nbuy milk", LengthMarker.write("buy milk", 90))
        assertEquals(45, LengthMarker.read("[length: 45m]"))
        assertEquals(120, LengthMarker.read("[length: 2h]"))
        assertNull(LengthMarker.read("no marker"))
    }
}
