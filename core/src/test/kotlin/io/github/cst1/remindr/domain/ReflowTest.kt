package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReflowTest {
    private fun h(hour: Int, minute: Int = 0) = hour * 60 + minute
    private fun slot(id: Long, from: Int, to: Int, movable: Boolean = true) = Slot(id, Span(from, to), movable)

    private val day = listOf(
        slot(1, h(9), h(10)),
        slot(2, h(10), h(11)),
        slot(3, h(11), h(11, 30)),
        slot(4, h(14), h(15)),
    )

    @Test
    fun draggingDownSwapsWithTheNeighbourAndPushesTheRest() {
        val r = Reflow.apply(day, 1, Span(h(10, 30), h(11, 30)))
        assertTrue(r.ok)
        assertEquals(Span(h(9, 30), h(10, 30)), r.placed[2])
        assertEquals(Span(h(11, 30), h(12)), r.placed[3])
        assertFalse(4L in r.placed)
    }

    @Test
    fun aBlockMostlyBelowTheHeldOneIsPushedDownInOrder() {
        val r = Reflow.apply(day, 1, Span(h(9, 45), h(10, 45)))
        assertEquals(Span(h(10, 45), h(11, 45)), r.placed[2])
        assertEquals(Span(h(11, 45), h(12, 15)), r.placed[3])
    }

    @Test
    fun movingOntoBlocksAbovePushesThemUp() {
        val r = Reflow.apply(day, 3, Span(h(9, 30), h(10)))
        assertTrue(r.ok)
        assertEquals(Span(h(8, 30), h(9, 30)), r.placed[1])
        assertEquals(Span(h(10), h(11)), r.placed[2] ?: Span(h(10), h(11)))
        assertEquals(Span(h(9, 30), h(10)), r.placed[3])
    }

    @Test
    fun aLongerBlockPushesWhatFollows() {
        val r = Reflow.apply(day, 1, Span(h(9), h(10, 45)))
        assertEquals(Span(h(10, 45), h(11, 45)), r.placed[2])
        assertEquals(Span(h(11, 45), h(12, 15)), r.placed[3])
    }

    @Test
    fun pushedBlocksJumpOverFixedOnes() {
        val withWall = day + slot(9, h(11, 30), h(12), movable = false)
        val r = Reflow.apply(withWall, 2, Span(h(10), h(11, 15)))
        assertTrue(r.ok)
        assertEquals(Span(h(12), h(12, 30)), r.placed[3])
        assertFalse(9L in r.placed)
        assertFalse(1L in r.placed)
    }

    @Test
    fun theHeldBlockCannotLandOnAFixedOne() {
        val withWall = day + slot(9, h(12), h(13), movable = false)
        val r = Reflow.apply(withWall, 4, Span(h(12, 30), h(13, 30)))
        assertFalse(r.ok)
        assertEquals(9L, r.blocker)
    }

    @Test
    fun nothingIsPushedPastMidnightOrBeforeIt() {
        val late = listOf(slot(1, h(22), h(23)), slot(2, h(23), h(23, 45)))
        assertEquals(2L, Reflow.apply(late, 1, Span(h(22, 45), h(23, 45))).blocker)
        val early = listOf(slot(1, h(0), h(1)), slot(2, h(1), h(2)))
        assertEquals(1L, Reflow.apply(early, 2, Span(h(0, 15), h(1, 15))).blocker)
        assertEquals(1L, Reflow.apply(early, 1, Span(h(23, 30), h(24, 30))).blocker)
    }

    @Test
    fun blocksThatAreNotInTheWayStay() {
        val r = Reflow.apply(day, 4, Span(h(16), h(17)))
        assertEquals(mapOf(4L to Span(h(16), h(17))), r.placed)
    }

    private fun flexible(id: Long, from: Int, to: Int, window: Span? = null, maxShift: Int? = null, min: Int = 15) =
        Slot(id, Span(from, to), Flex.FLEXIBLE, Limits(window, maxShift, min))

    @Test
    fun flexibleBlocksShrinkBeforeTheyMove() {
        val slots = listOf(slot(1, h(11), h(12)), flexible(2, h(12), h(13), min = 30))
        val shrunk = Reflow.apply(slots, 1, Span(h(11, 30), h(12, 30)))
        assertEquals(Span(h(12, 30), h(13)), shrunk.placed[2])
        val moved = Reflow.apply(slots, 1, Span(h(11, 45), h(12, 45)))
        assertEquals(Span(h(12, 45), h(13, 15)), moved.placed[2])
    }

    @Test
    fun flexibleBlocksStayInsideTheirWindow() {
        val lunch = flexible(2, h(12), h(13), window = Span(h(11, 30), h(14, 30)), min = 30)
        val slots = listOf(slot(1, h(11), h(12)), lunch)
        val shrunk = Reflow.apply(slots, 1, Span(h(12, 30), h(14)))
        assertEquals(Span(h(12), h(12, 30)), shrunk.placed[2])
        val r = Reflow.apply(slots, 1, Span(h(11, 45), h(14, 15)))
        assertEquals(2L, r.blocker)
        assertEquals(Refusal.WINDOW, r.refusal)
    }

    @Test
    fun theHeldBlockStopsAtItsLimits() {
        val lunch = flexible(2, h(12), h(13), window = Span(h(11, 30), h(14, 30)), min = 30)
        assertEquals(Span(h(13, 30), h(14, 30)) to Limit.WINDOW_END, Reflow.clamp(lunch, Span(h(19), h(20)), moving = true))
        assertEquals(Span(h(11, 30), h(12, 30)) to Limit.WINDOW_START, Reflow.clamp(lunch, Span(h(9), h(10)), moving = true))
        assertEquals(Span(h(12), h(12, 30)) to Limit.MIN_LENGTH, Reflow.clamp(lunch, Span(h(12), h(12, 15)), moving = false))
        val drift = flexible(3, h(15), h(16), maxShift = 60)
        assertEquals(Span(h(16), h(17)) to Limit.DRIFT, Reflow.clamp(drift, Span(h(18), h(19)), moving = true))
        assertEquals(Span(h(13), h(14)) to null, Reflow.clamp(slot(4, h(12), h(13)), Span(h(13), h(14)), moving = true))
    }

    @Test
    fun snapsToQuarterHours() {
        assertEquals(15, Reflow.snap(8.0))
        assertEquals(0, Reflow.snap(7.0))
        assertEquals(-15, Reflow.snap(-8.0))
        assertEquals(60, Reflow.snap(61.0))
    }
}
