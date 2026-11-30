package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class TransitionPlannerTest {
    private val day = LocalDateTime.of(2026, 12, 1, 0, 0)
    private val commute = Commute(home = "Home", defaultMinutes = 25)

    @Test
    fun sameLocationJustWrapsUp() {
        val a = Activity("a", "Deep work", day.withHour(10), day.withHour(12), "Office")
        val b = Activity("b", "Review", day.withHour(12), day.withHour(13), "Office")
        val t = TransitionPlanner.next(listOf(a, b), day.withHour(11), 10, commute)!!
        assertEquals(day.withHour(11).withMinute(50), t.at)
        assertEquals("Deep work", t.from?.title)
        assertNull(t.leaveBy)
    }

    @Test
    fun differentLocationAddsTravel() {
        val a = Activity("a", "Deep work", day.withHour(10), day.withHour(12), "Office")
        val b = Activity("b", "Lunch", day.withHour(13), day.withHour(14), "Café Flore")
        val t = TransitionPlanner.next(listOf(a, b), day.withHour(11), 10, commute)!!
        assertEquals(day.withHour(12).withMinute(35), t.leaveBy)
        assertEquals(day.withHour(12).withMinute(25), t.at)
        assertEquals(25, t.travelMinutes)
    }

    @Test
    fun onlineMeetingNeedsNoTravelAndExplicitEstimateWins() {
        val call = Activity("c", "Call", day.withHour(15), day.withHour(16), "https://meet.google.com/x")
        assertEquals(0, TransitionPlanner.travelBetween(null, call, commute))
        val gym = Activity("g", "Gym", day.withHour(18), day.withHour(19), "Gym", travelMinutes = 12)
        assertEquals(12, TransitionPlanner.travelBetween(call, gym, commute))
    }

    @Test
    fun passedTransitionSkipsToNext() {
        val a = Activity("a", "A", day.withHour(9), day.withHour(10), null)
        val b = Activity("b", "B", day.withHour(14), day.withHour(15), null)
        val t = TransitionPlanner.next(listOf(a, b), day.withHour(9).withMinute(58), 5, commute)!!
        assertEquals("B", t.to.title)
    }
}
