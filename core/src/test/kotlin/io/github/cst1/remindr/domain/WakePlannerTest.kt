package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class WakePlannerTest {
    private val day = LocalDate.of(2026, 12, 2)
    private val evening = LocalDateTime.of(2026, 12, 1, 21, 30)
    private val commute = Commute(home = "Home", work = "Office", defaultMinutes = 30)

    private fun at(h: Int, m: Int, d: LocalDate = day) = d.atTime(h, m)
    private fun activity(title: String, start: LocalDateTime, location: String? = null, travel: Int? = null) =
        Activity(title, title, start, start.plusHours(1), location, travel)

    @Test
    fun eveningPlansTomorrowAndSmallHoursPlanToday() {
        assertEquals(day, WakePlanner.targetDay(evening))
        assertEquals(day, WakePlanner.targetDay(at(0, 40)))
        assertEquals(day.plusDays(1), WakePlanner.targetDay(at(9, 0)))
    }

    @Test
    fun wakesBeforeTheFirstCommitmentWithTravelAndPrep() {
        val plan = WakePlanner.rule(day, evening, listOf(activity("Lunch", at(12, 30)), activity("Standup", at(9, 0), "Office")), commute, 60)!!
        assertEquals(at(7, 30), plan.at)
        assertEquals("Standup at 09:00, 30 min travel, 60 min to get ready", plan.reason)
    }

    @Test
    fun usesAKnownTravelTimeAndNoneForOnlineOrHome() {
        assertEquals(at(7, 15), WakePlanner.rule(day, evening, listOf(activity("Standup", at(9, 0), "Office", travel = 45)), commute, 60)!!.at)
        val online = WakePlanner.rule(day, evening, listOf(activity("Call", at(9, 0), "https://meet.google.com/abc-defg-hij")), commute, 45)!!
        assertEquals(at(8, 15), online.at)
        assertEquals("Call at 09:00, 45 min to get ready", online.reason)
        assertEquals(at(8, 0), WakePlanner.rule(day, evening, listOf(activity("Plumber", at(9, 0), "home")), commute, 60)!!.at)
    }

    @Test
    fun noAlarmForAFreeMorningOrWhenItIsTooLate() {
        assertNull(WakePlanner.rule(day, evening, listOf(activity("Lunch", at(12, 30)), activity("Yesterday", at(9, 0, day.minusDays(1)))), commute, 60))
        assertNull(WakePlanner.rule(day, at(2, 55), listOf(activity("Flight", at(4, 0))), commute, 60))
    }

    @Test
    fun aMorningRoutineAtHomeIsTheWakeUpTimeItself() {
        val routine = WakePlanner.rule(day, evening, listOf(activity("Étirements et café", at(5, 55)), activity("Standup", at(9, 0), "Office")), commute, 60)!!
        assertEquals(at(5, 55), routine.at)
        assertEquals("Étirements et café at 05:55 starts your morning", routine.reason)
        assertEquals(at(6, 30), WakePlanner.rule(day, evening, listOf(activity("Morning routine", at(6, 30))), commute, 60)!!.at)
        assertEquals(at(6, 30), WakePlanner.latest(day, listOf(activity("Yoga", at(6, 30), "home")), commute))
    }

    @Test
    fun aRoutineAwayFromHomeStillNeedsTravelAndPrep() {
        val plan = WakePlanner.rule(day, evening, listOf(activity("Yoga class", at(8, 0), "Studio Nord")), commute, 45)!!
        assertEquals(at(6, 45), plan.at)
        assertEquals(at(7, 20), WakePlanner.latest(day, listOf(activity("Yoga class", at(8, 0), "Studio Nord")), commute))
    }

    @Test
    fun acceptsAnyFutureMorningTimeOnTheTargetDay() {
        assertTrue(WakePlanner.accepts(at(5, 55), day, evening))
        assertTrue(WakePlanner.accepts(at(11, 30), day, evening))
        assertFalse(WakePlanner.accepts(at(2, 30), day, evening))
        assertFalse(WakePlanner.accepts(at(13, 0), day, evening))
        assertFalse(WakePlanner.accepts(at(7, 0, day.plusDays(1)), day, evening))
        assertFalse(WakePlanner.accepts(at(0, 45), day, at(0, 40)))
    }
}
