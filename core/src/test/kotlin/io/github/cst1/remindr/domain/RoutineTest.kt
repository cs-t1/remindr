package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutineTest {
    private val m = RoutineRun.MINUTE
    private val routine = Routine("Morning", listOf(RoutineStep("Water", 1), RoutineStep("Stretch", 10), RoutineStep("Coffee", 10)), afterWake = true)

    @Test
    fun routinesSurviveARoundTrip() {
        val odd = Routine("A|b", listOf(RoutineStep("Tea; then ~ toast", 5)))
        assertEquals(Routine("A/b", listOf(RoutineStep("Tea, then - toast", 5))), Routine.parse(odd.serialize()))
        assertEquals(routine, Routine.parse(routine.serialize()))
        Routine.DEFAULTS.forEach { assertEquals(it, Routine.parse(it.serialize())) }
        assertNull(Routine.parse("Empty|false|"))
        assertEquals(21, routine.minutes)
    }

    @Test
    fun stepsRunInOrderAndTheTimerRestartsOnEachStep() {
        var run = RoutineRun.start(routine, 0)
        assertEquals(0, run.current)
        assertEquals(1 * m, run.stepEnd())
        assertEquals(21 * m, run.finishAt(0))
        run = run.toggle(0, 2 * m)
        assertEquals(1, run.current)
        assertEquals(12 * m, run.stepEnd())
        assertEquals(22 * m, run.finishAt(2 * m))
        assertEquals(30 * m, run.finishAt(20 * m))
        run = run.extend(5)
        assertEquals(17 * m, run.stepEnd())
        run = run.skip(3 * m)
        assertEquals(2, run.current)
        assertEquals(13 * m, run.stepEnd())
        run = run.toggle(2, 4 * m)
        assertTrue(run.finished)
        assertNull(run.stepEnd())
    }

    @Test
    fun tickingALaterStepKeepsTheCurrentTimer() {
        val run = RoutineRun.start(routine, 0).toggle(2, 30_000)
        assertEquals(0, run.current)
        assertEquals(0L, run.stepStartedAt)
        assertEquals(11 * m, run.finishAt(0))
        val back = run.toggle(0, m).toggle(0, 2 * m)
        assertEquals(0, back.current)
        assertFalse(back.finished)
    }

    @Test
    fun runsSurviveARoundTrip() {
        val run = RoutineRun.start(routine, 1_000).toggle(0, 5_000).extend(2).skip(9_000)
        assertEquals(run, RoutineRun.parse(run.serialize()))
        assertNull(RoutineRun.parse("garbage"))
    }
}
