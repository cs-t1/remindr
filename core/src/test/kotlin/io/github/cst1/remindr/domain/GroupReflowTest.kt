package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupReflowTest {
    private fun h(hour: Int, minute: Int = 0) = hour * 60 + minute

    private val errand = listOf(
        Member(1, Span(h(13, 30), h(14)), Flex.ATTACHED, group = "g1"),
        Member(2, Span(h(14), h(15)), Flex.FREE, group = "g1"),
        Member(3, Span(h(15), h(15, 30)), Flex.ATTACHED, group = "g1"),
    )

    @Test
    fun movingTheErrandMovesItsTravel() {
        val p = GroupReflow.plan(errand, 2, Edit.MOVE, 60)
        assertTrue(p.ok)
        assertEquals(Span(h(14, 30), h(15)), p.placed[1])
        assertEquals(Span(h(15), h(16)), p.placed[2])
        assertEquals(Span(h(16), h(16, 30)), p.placed[3])
    }

    @Test
    fun resizingTheErrandKeepsTravelOnItsEdges() {
        val longer = GroupReflow.plan(errand, 2, Edit.END, 30)
        assertEquals(Span(h(13, 30), h(14)), longer.placed[1])
        assertEquals(Span(h(14), h(15, 30)), longer.placed[2])
        assertEquals(Span(h(15, 30), h(16)), longer.placed[3])
        val earlier = GroupReflow.plan(errand, 2, Edit.START, -30)
        assertEquals(Span(h(13), h(13, 30)), earlier.placed[1])
        assertEquals(Span(h(15), h(15, 30)), earlier.placed[3])
    }

    @Test
    fun draggingTravelMovesTheWholeGroupButCannotResizeIt() {
        val moved = GroupReflow.plan(errand, 1, Edit.MOVE, -30)
        assertEquals(Span(h(13, 30), h(14, 30)), moved.placed[2])
        assertEquals(2L, moved.lead)
        val resized = GroupReflow.plan(errand, 3, Edit.END, 30)
        assertFalse(resized.ok)
        assertEquals(Refusal.ATTACHED, resized.refusal)
    }

    @Test
    fun otherBlocksMakeRoomForTheWholeGroup() {
        val day = errand + Member(4, Span(h(16), h(17)), Flex.FREE)
        val p = GroupReflow.plan(day, 2, Edit.MOVE, 60)
        assertEquals(Span(h(16, 30), h(17, 30)), p.placed[4])
    }

    @Test
    fun aGroupIsPushedAsOneBlock() {
        val day = errand + Member(4, Span(h(12), h(13)), Flex.FREE)
        val p = GroupReflow.plan(day, 4, Edit.MOVE, 75)
        assertTrue(p.ok)
        assertEquals(Span(h(14, 15), h(14, 45)), p.placed[1])
        assertEquals(Span(h(14, 45), h(15, 45)), p.placed[2])
        assertEquals(Span(h(15, 45), h(16, 15)), p.placed[3])
    }

    @Test
    fun fixedBlocksStillBlockTheWholeGroup() {
        val day = errand + Member(4, Span(h(16), h(17)), Flex.FIXED)
        val p = GroupReflow.plan(day, 2, Edit.MOVE, 60)
        assertFalse(p.ok)
        assertEquals(4L, p.blocker)
    }

    @Test
    fun singleBlocksBehaveAsBefore() {
        val day = listOf(Member(1, Span(h(9), h(10)), Flex.FREE), Member(2, Span(h(10), h(11)), Flex.FREE))
        val p = GroupReflow.plan(day, 1, Edit.MOVE, 30)
        assertEquals(Span(h(9, 30), h(10, 30)), p.placed[1])
        assertEquals(Span(h(10, 30), h(11, 30)), p.placed[2])
    }

    @Test
    fun aGroupJumpsPastLunchWhenLunchHasNowhereToGo() {
        val day = listOf(
            Member(1, Span(h(8, 10), h(8, 55)), Flex.ATTACHED, group = "g"),
            Member(2, Span(h(9), h(10, 30)), Flex.FREE, group = "g"),
            Member(3, Span(h(10, 45), h(11, 30)), Flex.ATTACHED, group = "g"),
            Member(4, Span(h(12), h(13)), Flex.FLEXIBLE, Limits(window = Span(h(11, 30), h(14, 30)), minLength = 30)),
        )
        assertFalse(GroupReflow.plan(day, 2, Edit.MOVE, 180).ok)
        val r = GroupReflow.reach(day, 2, Edit.MOVE, 180)
        assertTrue(r.plan.ok)
        assertEquals(4L, r.passed)
        assertTrue(r.delta > 180)
        assertTrue(r.plan.placed.getValue(4).end <= r.plan.placed.getValue(1).start)
    }

    @Test
    fun reachLeavesWorkingMovesAlone() {
        val r = GroupReflow.reach(errand, 2, Edit.MOVE, 60)
        assertEquals(60, r.delta)
        assertEquals(null, r.passed)
    }

    @Test
    fun aGroupJumpsPastLunchAndACallWhenNothingFitsBetween() {
        val day = listOf(
            Member(1, Span(h(9, 51), h(10, 51)), Flex.ATTACHED, group = "g"),
            Member(2, Span(h(10, 51), h(12, 6)), Flex.FREE, group = "g"),
            Member(3, Span(h(12, 9), h(13)), Flex.ATTACHED, group = "g"),
            Member(4, Span(h(13), h(13, 30)), Flex.FLEXIBLE, Limits(window = Span(h(11, 30), h(14, 30)), minLength = 30)),
            Member(5, Span(h(13, 30), h(14, 30)), Flex.FREE),
            Member(6, Span(h(14, 30), h(15, 30)), Flex.FIXED),
        )
        assertTrue(GroupReflow.plan(day, 2, Edit.MOVE, 60).ok)
        assertFalse(GroupReflow.plan(day, 2, Edit.MOVE, 75).ok)
        val r = GroupReflow.reach(day, 2, Edit.MOVE, 75)
        assertTrue(r.plan.ok)
        assertTrue(r.plan.placed.getValue(1).start >= h(15, 30))
        assertTrue(r.passed != null)
    }

    @Test
    fun aBehindMainCarriesItsTravelAndLeavesBlocksOnTopAlone() {
        val main = Member(1, Span(h(9), h(17)), Flex.BACKGROUND, group = "o")
        val legs = listOf(
            Member(2, Span(h(8, 30), h(9)), Flex.ATTACHED, group = "o"),
            Member(3, Span(h(17), h(17, 30)), Flex.ATTACHED, group = "o"),
        )
        val others = listOf(
            Member(4, Span(h(11), h(11, 30)), Flex.FREE),
            Member(5, Span(h(17, 30), h(18, 30)), Flex.FREE),
        )
        val c = GroupReflow.carry(main, legs, others, Edit.MOVE, 60)
        assertTrue(c.ok)
        assertEquals(Span(h(10), h(18)), c.main)
        assertEquals(Span(h(9, 30), h(10)), c.placed[2])
        assertEquals(Span(h(18), h(18, 30)), c.placed[3])
        assertEquals(null, c.placed[4])
        assertTrue(c.placed.getValue(5).end <= h(18) || c.placed.getValue(5).start >= h(18, 30))
        val longer = GroupReflow.carry(main, legs, others, Edit.START, -60)
        assertEquals(Span(h(8), h(17)), longer.main)
        assertEquals(Span(h(7, 30), h(8)), longer.placed[2])
        assertEquals(Span(h(17), h(17, 30)), longer.placed[3])
    }

    @Test
    fun aBehindMainStopsWhenItsTravelHitsAFixedBlock() {
        val main = Member(1, Span(h(9), h(17)), Flex.BACKGROUND, group = "o")
        val legs = listOf(Member(3, Span(h(17), h(17, 30)), Flex.ATTACHED, group = "o"))
        val c = GroupReflow.carry(main, legs, listOf(Member(4, Span(h(17, 30), h(18)), Flex.FIXED)), Edit.MOVE, 30)
        assertFalse(c.ok)
        assertEquals(4L, c.blocker)
    }
}
