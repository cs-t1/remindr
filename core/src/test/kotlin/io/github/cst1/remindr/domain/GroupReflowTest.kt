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
}
